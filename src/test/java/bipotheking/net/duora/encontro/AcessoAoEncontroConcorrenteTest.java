package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.CodigoWeb;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

/** Duas conexões SQL reais demonstram a ordem registro → sessão e o ponto de autorização. */
@Import(EncontrosDeTeste.class)
class AcessoAoEncontroConcorrenteTest extends BancoDeTeste {
  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private EntregaEspia espia;
  @Autowired private Encontros encontros;
  @Autowired private AcessoAoEncontro acesso;
  @Autowired private Sessoes sessoes;
  @Autowired private RepositorioDeSalas repositorio;
  @Autowired private AssentoController assento;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private TransactionTemplate transacao;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void acaoAutorizadaSeguraSessaoAteCommitERevogacaoEspera() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String id = pares.parear(ana, bia);
    SessaoAtiva sessao = sessao(ana);
    CountDownLatch autorizada = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    AtomicInteger pid = new AtomicInteger();

    try (ExecutorService tarefas = Executors.newFixedThreadPool(2)) {
      Future<Visao> acao =
          tarefas.submit(() ->
              acesso.executar(
                  sessao,
                  () -> {
                    limitarEspera();
                    autorizada.countDown();
                    esperar(liberar);
                    return encontros.consultar(ana.id()).orElseThrow();
                  }));
      try {
        esperar(autorizada);
        Future<?> revogacao =
            tarefas.submit(() ->
                transacao.executeWithoutResult(status -> {
                  limitarEspera();
                  pid.set(pid());
                  sessoes.revogarTodas(ana.id());
                }));
        aguardarLock(pid);
        assertThat(revogacao.isDone()).isFalse();
        liberar.countDown();

        assertThat(acao.get(10, TimeUnit.SECONDS).encontroId()).isEqualTo(id);
        revogacao.get(10, TimeUnit.SECONDS);
        assertRecusaDeSessao(sessao);
      } finally {
        liberar.countDown();
      }
    }
  }

  @Test
  void revogacaoQueCommitouAntesDaGuardaImpedeAcaoTardia() {
    ContaDeTeste ana = conta("Ana");
    String id = pares.parear(ana, conta("Bia"));
    SessaoAtiva sessao = sessao(ana);
    sessoes.revogarTodas(ana.id());

    assertRecusaDeSessao(sessao);

    assertThat(encontros.presente(id, ana.id())).isFalse();
  }

  @Test
  void assentoQueEsperouRegistroRevalidaSessaoAntesDeGerarCookieOuPresenca() throws Exception {
    ContaDeTeste ana = conta("Ana");
    String id = pares.parear(ana, conta("Bia"));
    SessaoAtiva sessao = sessao(ana);
    String snapshot =
        jdbc.sql("select estado::text from encontro where id = :id")
            .param("id", java.util.UUID.fromString(id))
            .query(String.class)
            .single();
    CountDownLatch travado = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    AtomicInteger pid = new AtomicInteger();

    try (ExecutorService tarefas = Executors.newFixedThreadPool(2)) {
      Future<?> bloqueio =
          tarefas.submit(() ->
              transacao.executeWithoutResult(status -> {
                limitarEspera();
                repositorio.travarEstado();
                travado.countDown();
                esperar(liberar);
              }));
      try {
        esperar(travado);
        Future<?> pedido =
            tarefas.submit(() ->
                assertThatThrownBy(() ->
                        transacao.executeWithoutResult(status -> {
                          limitarEspera();
                          pid.set(pid());
                          assento.reivindicar(sessao, id);
                        }))
                    .isInstanceOfSatisfying(
                        ErroDeNegocio.class,
                        erro -> assertThat(erro.codigo()).isEqualTo(CodigoWeb.NAO_AUTENTICADO)));
        aguardarLock(pid);
        sessoes.revogarTodas(ana.id());
        liberar.countDown();
        bloqueio.get(10, TimeUnit.SECONDS);
        pedido.get(10, TimeUnit.SECONDS);
      } finally {
        liberar.countDown();
      }
    }

    assertThat(
            jdbc.sql("select estado::text from encontro where id = :id")
                .param("id", java.util.UUID.fromString(id))
                .query(String.class)
                .single())
        .isEqualTo(snapshot);
    assertThat(encontros.presente(id, ana.id())).isFalse();
    assertThat(
            jdbc.sql("select versao from encontro where id = :id")
                .param("id", java.util.UUID.fromString(id))
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void sessaoQueVenceEnquantoEsperaOLockNaoAutorizaAcao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    String id = pares.parear(ana, conta("Bia"));
    SessaoAtiva sessao = sessao(ana);
    CountDownLatch travada = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    AtomicInteger pid = new AtomicInteger();

    try (ExecutorService tarefas = Executors.newFixedThreadPool(2)) {
      Future<?> bloqueio =
          tarefas.submit(() ->
              transacao.executeWithoutResult(status -> {
                limitarEspera();
                jdbc.sql("select id from sessao where id = :id for update")
                    .param("id", sessao.id())
                    .query(java.util.UUID.class)
                    .single();
                travada.countDown();
                esperar(liberar);
              }));
      try {
        esperar(travada);
        Future<?> acao =
            tarefas.submit(() ->
                assertThatThrownBy(() ->
                        transacao.executeWithoutResult(status -> {
                          limitarEspera();
                          pid.set(pid());
                          acesso.executar(sessao, () -> encontros.consultar(ana.id()));
                        }))
                    .isInstanceOfSatisfying(
                        ErroDeNegocio.class,
                        erro -> assertThat(erro.codigo()).isEqualTo(CodigoWeb.NAO_AUTENTICADO)));
        aguardarLock(pid);
        relogio.avancar(Duration.ofDays(31));
        liberar.countDown();
        bloqueio.get(10, TimeUnit.SECONDS);
        acao.get(10, TimeUnit.SECONDS);
      } finally {
        liberar.countDown();
      }
    }

    assertThat(
            jdbc.sql("select estado->>'faseDoEncontro' from encontro where id = :id")
                .param("id", java.util.UUID.fromString(id))
                .query(String.class)
                .single())
        .isEqualTo("AGUARDANDO_PRESENCA");
  }

  @Test
  void exclusaoEsperaAcaoNoRegistroSemInverterLocks() throws Exception {
    ContaDeTeste ana = conta("Ana");
    pares.parear(ana, conta("Bia"));
    SessaoAtiva sessao = sessao(ana);
    CountDownLatch autorizada = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    AtomicInteger pid = new AtomicInteger();

    try (ExecutorService tarefas = Executors.newFixedThreadPool(2)) {
      Future<?> acao =
          tarefas.submit(() ->
              acesso.executar(
                  sessao,
                  () -> {
                    limitarEspera();
                    autorizada.countDown();
                    esperar(liberar);
                    return encontros.consultar(ana.id()).orElseThrow();
                  }));
      try {
        esperar(autorizada);
        Future<?> apagar =
            tarefas.submit(() ->
                transacao.executeWithoutResult(status -> {
                  limitarEspera();
                  pid.set(pid());
                  exclusao.excluir(ana.id(), true);
                }));
        aguardarLock(pid);
        liberar.countDown();
        acao.get(10, TimeUnit.SECONDS);
        apagar.get(10, TimeUnit.SECONDS);
        assertRecusaDeSessao(sessao);
      } finally {
        liberar.countDown();
      }
    }
    assertThat(encontros.salaAtivaDe(ana.id())).isEmpty();
  }

  @Test
  void exclusaoQueCommitouAntesImpedeAcaoTardia() {
    ContaDeTeste ana = conta("Ana");
    pares.parear(ana, conta("Bia"));
    SessaoAtiva sessao = sessao(ana);
    exclusao.excluir(ana.id(), true);

    assertRecusaDeSessao(sessao);
    assertThat(encontros.salaAtivaDe(ana.id())).isEmpty();
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, LocalDate.of(1995, 3, 1));
  }

  private SessaoAtiva sessao(ContaDeTeste conta) {
    return sessoes.validar(conta.cookie().split("=", 2)[1], OrigemDeTeste.LOCAL).orElseThrow();
  }

  private void assertRecusaDeSessao(SessaoAtiva sessao) {
    assertThatThrownBy(() -> acesso.executar(sessao, () -> encontros.consultar(sessao.conta())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoWeb.NAO_AUTENTICADO));
  }

  private int pid() {
    return jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
  }

  private void limitarEspera() {
    jdbc.sql("set local lock_timeout = '8s'").update();
  }

  private void aguardarLock(AtomicInteger pid) {
    await()
        .atMost(Duration.ofSeconds(5))
        .until(() ->
            pid.get() != 0
                && jdbc.sql(
                        "select wait_event_type = 'Lock' from pg_stat_activity where pid = :pid")
                    .param("pid", pid.get())
                    .query(Boolean.class)
                    .optional()
                    .orElse(false));
  }

  private static void esperar(CountDownLatch sinal) {
    try {
      if (!sinal.await(10, TimeUnit.SECONDS)) {
        throw new AssertionError("A outra conexão não alcançou o ponto combinado.");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError(e);
    }
  }
}
