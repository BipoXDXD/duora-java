package bipotheking.net.duora.eventos.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.EstadoInicial;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.eventos.infra.NoDeEventos;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.web.BancoDeTeste;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

abstract class FixtureDeStreams extends BancoDeTeste {
  @Autowired private DataSource fonte;
  @Autowired private ContasDeTeste contas;
  @Autowired protected Sessoes sessoes;
  @Autowired protected ExclusaoDeConta exclusao;
  @Autowired protected TransactionTemplate transacaoDaAplicacao;
  protected NoDeEventos a;
  protected NoDeEventos b;
  protected StreamsSse streamsA;
  protected StreamsSse streamsB;
  protected SessaoAtiva sessao;
  protected String token;

  @BeforeEach
  void prepararNos() throws Exception {
    a = new NoDeEventos(fonte);
    b = new NoDeEventos(fonte);
    var criada = contas.criarAtiva();
    ContaId conta = criada.id();
    token = criada.cookie().split("=", 2)[1];
    UUID id =
        jdbc.sql("select id from sessao where conta_id = :conta")
            .param("conta", conta.valor())
            .query(UUID.class)
            .single();
    jdbc.sql("update sessao set expira_em = clock_timestamp() + interval '1 day'").update();
    sessao = new SessaoAtiva(id, conta, EstadoConta.ATIVA, false);
    streamsA = registro(a);
    streamsB = registro(b);
    streamsA.start();
    streamsB.start();
  }

  protected StreamsSse registro(NoDeEventos no) {
    return registro(
        no,
        Duration.ofMillis(100),
        Duration.ofSeconds(25),
        List.of(conta -> List.of(new Evento("fila.inicial", Map.of()))));
  }

  protected StreamsSse registro(
      NoDeEventos no, Duration intervalo, Duration batimento, List<EstadoInicial> estados) {
    return new StreamsSse(
        no.eventos,
        no.streams,
        estados,
        JsonMapper.builder().build(),
        RandomGenerator.getDefault(),
        new SimpleMeterRegistry(),
        Duration.ofMinutes(30),
        batimento,
        intervalo,
        Duration.ofSeconds(5),
        Duration.ofSeconds(10)) {
      @Override
      SseEmitter criarEmissor() {
        return new Captura();
      }
    };
  }

  protected SessaoAtiva segundaSessao() {
    String outro = sessoes.abrir(sessao.conta(), OrigemDeTeste.LOCAL);
    UUID id =
        jdbc.sql("select id from sessao where token_hash = :resumo")
            .param("resumo", Resumos.sha256(outro))
            .query(UUID.class)
            .single();
    jdbc.sql("update sessao set expira_em = clock_timestamp() + interval '1 day' where id = :id")
        .param("id", id)
        .update();
    return new SessaoAtiva(id, sessao.conta(), EstadoConta.ATIVA, false);
  }

  @AfterEach
  void fecharNos() {
    streamsA.stop();
    streamsB.stop();
    a.close();
    b.close();
  }

  protected Captura abrir(StreamsSse streams) throws Exception {
    Captura captura = (Captura) streams.abrir(sessao, OptionalLong.empty());
    assertThat(captura.proximo()).contains("fila.inicial");
    return captura;
  }

  protected void publicar(NoDeEventos no, String nome) {
    no.transacao.executeWithoutResult(status -> {
      no.eventos.travarConta(sessao.conta());
      no.eventos.gravar(sessao.conta(), new Evento(nome, Map.of("valor", 1)), Instant.now());
    });
  }

  protected static void esperar(BooleanSupplier condicao) throws Exception {
    long limite = System.nanoTime() + Duration.ofSeconds(3).toNanos();
    while (!condicao.getAsBoolean()) {
      assertThat(System.nanoTime()).as("efeito assíncrono no prazo saudável").isLessThan(limite);
      TimeUnit.MILLISECONDS.sleep(5);
    }
  }

  static final class Captura extends SseEmitter {
    final BlockingQueue<String> blocos = new LinkedBlockingQueue<>();
    final CountDownLatch fim = new CountDownLatch(1);
    final CountDownLatch conclusaoAcionada = new CountDownLatch(1);
    final CountDownLatch liberarConclusao = new CountDownLatch(1);
    final CountDownLatch entrouNoEnvio = new CountDownLatch(1);
    final CountDownLatch liberarEnvio = new CountDownLatch(1);
    final CountDownLatch saiuDoEnvioBloqueado = new CountDownLatch(1);
    final List<Runnable> conclusoes = new CopyOnWriteArrayList<>();
    final AtomicInteger tentativas = new AtomicInteger();
    private final AtomicBoolean concluida = new AtomicBoolean();
    volatile boolean bloquear;
    volatile boolean bloquearConclusao;

    @Override
    public void send(SseEventBuilder evento) throws IOException {
      tentativas.incrementAndGet();
      try {
        if (bloquear) {
          entrouNoEnvio.countDown();
          try {
            if (!liberarEnvio.await(5, TimeUnit.SECONDS)) {
              throw new IOException("envio de teste sem liberação");
            }
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
          }
        }
        if (fim.getCount() == 0) {
          throw new IllegalStateException("emissor encerrado");
        }
        StringBuilder texto = new StringBuilder();
        evento.build().forEach(dado -> texto.append(dado.getData()));
        blocos.add(texto.toString());
      } finally {
        if (bloquear) {
          saiuDoEnvioBloqueado.countDown();
        }
      }
    }

    @Override
    public void onCompletion(Runnable callback) {
      conclusoes.add(callback);
    }

    @Override
    public void complete() {
      conclusaoAcionada.countDown();
      if (bloquearConclusao) {
        try {
          if (!liberarConclusao.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("conclusão de teste não liberada");
          }
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException(e);
        }
      }
      if (concluida.compareAndSet(false, true)) {
        fim.countDown();
        conclusoes.forEach(Runnable::run);
      }
    }

    String proximo() throws Exception {
      String bloco = blocos.poll(3, TimeUnit.SECONDS);
      assertThat(bloco).as("envelope recebido").isNotNull();
      return bloco;
    }

    void esperarFim() throws Exception {
      assertThat(fim.await(3, TimeUnit.SECONDS))
          .as("acionamento independente de encerramento")
          .isTrue();
    }
  }
}
