package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.ContextoDeStream;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.eventos.FiltroDeEventoEfemero;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Registro;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.voz.dominio.AcaoDaChamada;
import bipotheking.net.duora.voz.infra.FiltroDeSinalDeVoz;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "duora.eventos.batimento=PT0.2S")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SinalEfemeroDeVozTest {

  private static final Duration ESPERA = Duration.ofSeconds(6);
  private static final String BATIMENTO = "stream.batimento";
  private static final String MARCADOR = "voz.marcador";
  private static final String SDP_AUDIO =
      "v=0\r\no=- 1 1 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n";

  @Value("${local.server.port}")
  private int porta;

  @Autowired private ContasDeTeste contas;
  @Autowired private Chamadas chamadas;
  @Autowired private CanalDeEventos canal;
  @Autowired private Conexoes conexoes;
  @Autowired private Sessoes sessoes;
  @Autowired private JdbcClient jdbc;
  @Autowired private JsonMapper json;
  @Autowired private TransactionTemplate transacao;
  @MockitoSpyBean private FiltroDeSinalDeVoz filtroVoz;
  @MockitoSpyBean private RepositorioDeStreams streamsRepo;

  private final List<ClienteSse> abertos = new ArrayList<>();

  @BeforeEach
  void limpar() {
    reset(filtroVoz, streamsRepo);
  }

  @AfterEach
  void fechar() {
    reset(filtroVoz, streamsRepo);
    abertos.forEach(ClienteSse::close);
    abertos.clear();
  }

  @Test
  void sinalDirigidoChegaSoAoClienteDonoESemContaIdNemReplayNaReconexao() throws Exception {
    ContaDeTeste ana = criarAtivaValida();
    ContaDeTeste bia = criarAtivaValida();
    UUID conexao = conectar(ana, bia);
    UUID clienteAna = UUID.randomUUID();
    UUID clienteBiaDono = UUID.randomUUID();
    UUID clienteBiaOutraAba = UUID.randomUUID();

    VisaoDaChamada visao =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()), sessao(ana), clienteAna);
    chamadas.atualizar(visao.chamadaId(), sessao(bia), clienteBiaDono, 0, AcaoDaChamada.ACEITAR);

    ClienteSse streamDono = abrir(bia, clienteBiaDono, Map.of());
    ClienteSse streamOutraAba = abrir(bia, clienteBiaOutraAba, Map.of());

    // Estado inicial traz apenas voz.chamada com {chamadaId, versao}, sem SDP.
    Bloco inicialDono = streamDono.proximo();
    assertThat(inicialDono.evento()).isEqualTo("voz.chamada");
    JsonNode refJson = json.readTree(inicialDono.dados());
    assertThat(refJson.size()).isEqualTo(2);
    assertThat(refJson.get("chamadaId").asString()).isEqualTo(visao.chamadaId().toString());
    assertThat(inicialDono.dados())
        .doesNotContain("sdp", ana.id().valor().toString(), bia.id().valor().toString());
    assertThat(streamOutraAba.proximo().evento()).isEqualTo("voz.chamada");

    // Envia sinal da Ana para Bia (negociação 1).
    chamadas.sinalizar(
        visao.chamadaId(),
        sessao(ana),
        clienteAna,
        1,
        new SinalDeVoz.Descricao("offer", SDP_AUDIO));

    Bloco recebido = streamDono.proximo();
    assertThat(recebido.evento()).isEqualTo("voz.sinal");
    assertThat(recebido.id()).isNull();
    assertThat(recebido.dados())
        .doesNotContain(ana.id().valor().toString(), bia.id().valor().toString());
    JsonNode sinalJson = json.readTree(recebido.dados());
    assertThat(sinalJson.get("chamadaId").asString()).isEqualTo(visao.chamadaId().toString());
    assertThat(sinalJson.get("negociacao").asLong()).isEqualTo(1L);
    assertThat(sinalJson.get("descricao").get("type").asString()).isEqualTo("offer");

    // Outra aba da mesma sessão não recebeu o sinal; marcador chega sem nenhum voz.sinal antes.
    canal.publicarEfemero(bia.id(), new Evento(MARCADOR, Map.of("ok", true)));
    assertThat(streamOutraAba.proximo().evento()).isEqualTo(MARCADOR);
    assertThat(streamDono.proximo().evento()).isEqualTo(MARCADOR);

    // Publica evento durável para gerar Last-Event-ID, fecha e reconecta: sinal antigo nunca
    // reaparece.
    transacao.executeWithoutResult(
        _ -> canal.publicar(bia.id(), new Evento("voz.teste.duravel", Map.of("n", 1))));
    Bloco duravel = streamDono.proximo();
    String lastId = duravel.id();
    assertThat(lastId).isNotBlank();
    streamDono.close();

    ClienteSse reconectado = abrir(bia, clienteBiaDono, Map.of("Last-Event-ID", lastId));
    canal.publicarEfemero(bia.id(), new Evento(MARCADOR, Map.of("apos", true)));
    Bloco apos = reconectado.proximo();
    assertThat(apos.evento()).isEqualTo(MARCADOR);
  }

  @Test
  void efemeroExpiradoEm10sERollbackNaoEntregamSinal() throws Exception {
    ContaDeTeste ana = criarAtivaValida();
    ContaDeTeste bia = criarAtivaValida();
    UUID conexao = conectar(ana, bia);
    UUID clienteAna = UUID.randomUUID();
    UUID clienteBia = UUID.randomUUID();

    VisaoDaChamada visao =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()), sessao(ana), clienteAna);
    chamadas.atualizar(visao.chamadaId(), sessao(bia), clienteBia, 0, AcaoDaChamada.ACEITAR);

    ClienteSse streamBia = abrir(bia, clienteBia, Map.of());
    assertThat(streamBia.proximo().evento()).isEqualTo("voz.chamada");

    // Insere efêmero já vencido (TTL 10s esgotado) diretamente na mailbox do stream.
    UUID streamId =
        jdbc.sql(
                """
                select id from stream_sse
                where conta_id = :conta and cliente_id = :cliente and not substituido
                order by ordem desc limit 1
                """)
            .param("conta", bia.id().valor())
            .param("cliente", clienteBia)
            .query(UUID.class)
            .single();
    jdbc.sql(
            """
            insert into stream_efemero (stream_id, nome, dados, vence_em)
            values (:stream, 'voz.sinal', cast(:dados as jsonb), clock_timestamp() - interval '1 second')
            """)
        .param("stream", streamId)
        .param(
            "dados",
            json.writeValueAsString(
                Map.of(
                    "chamadaId",
                    visao.chamadaId(),
                    "negociacao",
                    1,
                    "candidato",
                    Map.of("candidate", "candidate:1 1 UDP 1 127.0.0.1 9 typ host"))))
        .update();

    canal.publicarEfemero(bia.id(), new Evento(MARCADOR, Map.of("limpo", true)));
    assertThat(streamBia.proximo().evento()).isEqualTo(MARCADOR);

    // Rollback ao publicar sinal não deixa resíduo em stream_efemero nem entrega.
    jdbc.sql(
            """
            create function v4_rejeitar_efemero() returns trigger language plpgsql as $$
            begin raise exception 'v4 rollback efemero'; end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger v4_rejeitar_efemero before insert on stream_efemero
            for each row execute function v4_rejeitar_efemero()
            """)
        .update();
    try {
      assertThatThrownBy(() ->
              chamadas.sinalizar(
                  visao.chamadaId(), sessao(ana), clienteAna, 1, new SinalDeVoz.Candidato(null)))
          .isInstanceOf(RuntimeException.class);
      assertThat(
              jdbc.sql("select count(*) from stream_efemero where stream_id = :stream")
                  .param("stream", streamId)
                  .query(Long.class)
                  .single())
          .isZero();
    } finally {
      jdbc.sql("drop trigger if exists v4_rejeitar_efemero on stream_efemero").update();
      jdbc.sql("drop function if exists v4_rejeitar_efemero()").update();
    }
  }

  @Test
  void writerBloqueadoDuranteRevogacaoEEpochTrocadoAntesDoEnvioNegamEntrega() throws Exception {
    ContaDeTeste ana = criarAtivaValida();
    ContaDeTeste bia = criarAtivaValida();
    UUID conexao = conectar(ana, bia);
    UUID clienteAna = UUID.randomUUID();
    UUID clienteBia = UUID.randomUUID();

    VisaoDaChamada visao =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()), sessao(ana), clienteAna);
    chamadas.atualizar(visao.chamadaId(), sessao(bia), clienteBia, 0, AcaoDaChamada.ACEITAR);

    ClienteSse streamBia = abrir(bia, clienteBia, Map.of());
    assertThat(streamBia.proximo().evento()).isEqualTo("voz.chamada");

    // 1) Bloqueia FiltroDeSinalDeVoz na entrada, revoga conexão no meio e libera: zero entrega após
    // revogação.
    CountDownLatch entrouFiltro = new CountDownLatch(1);
    CountDownLatch liberarFiltro = new CountDownLatch(1);
    AtomicInteger sinaisEntreguesDepoisDeNovaAutorizacaoNegada = new AtomicInteger();

    doAnswer(
            inv -> {
              String nome = inv.getArgument(1);
              if ("voz.sinal".equals(nome)) {
                entrouFiltro.countDown();
                assertThat(liberarFiltro.await(5, TimeUnit.SECONDS)).isTrue();
              }
              return inv.callRealMethod();
            })
        .when(filtroVoz)
        .permite(any(), any(), any());

    chamadas.sinalizar(
        visao.chamadaId(),
        sessao(ana),
        clienteAna,
        1,
        new SinalDeVoz.Descricao("offer", SDP_AUDIO));

    assertThat(entrouFiltro.await(5, TimeUnit.SECONDS)).isTrue();
    conexoes.desfazer(conexao, ana.id());
    liberarFiltro.countDown();

    // Stream continua vivo para marcador, mas voz.sinal bloqueado pela revogação não sai.
    canal.publicarEfemero(bia.id(), new Evento(MARCADOR, Map.of("pos", true)));
    List<Bloco> recebidos = new ArrayList<>();
    Bloco b;
    do {
      b = streamBia.proximo();
      recebidos.add(b);
      if ("voz.sinal".equals(b.evento())) {
        sinaisEntreguesDepoisDeNovaAutorizacaoNegada.incrementAndGet();
      }
    } while (!MARCADOR.equals(b.evento()));
    assertThat(sinaisEntreguesDepoisDeNovaAutorizacaoNegada.get()).isZero();
    streamBia.close();
    reset(filtroVoz);

    // 2) Epoch (stream_conta.geracao) trocado entre seleção/filtro e verificarEnvelope do enviar().
    ContaDeTeste carla = criarAtivaValida();
    ContaDeTeste dora = criarAtivaValida();
    UUID conexao2 = conectar(carla, dora);
    UUID clienteCarla = UUID.randomUUID();
    UUID clienteDora = UUID.randomUUID();
    VisaoDaChamada v2 =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao2.toString()),
            sessao(carla),
            clienteCarla);
    chamadas.atualizar(v2.chamadaId(), sessao(dora), clienteDora, 0, AcaoDaChamada.ACEITAR);

    ClienteSse streamDora = abrir(dora, clienteDora, Map.of());
    assertThat(streamDora.proximo().evento()).isEqualTo("voz.chamada");

    CountDownLatch filtroPassou = new CountDownLatch(1);
    CountDownLatch liberarEnvelope = new CountDownLatch(1);
    AtomicBoolean armarTrocaEpoch = new AtomicBoolean(false);
    AtomicInteger sinaisAposTroca = new AtomicInteger();

    doAnswer(
            inv -> {
              boolean permitido = (boolean) inv.callRealMethod();
              if ("voz.sinal".equals(inv.getArgument(1))) {
                armarTrocaEpoch.set(true);
                filtroPassou.countDown();
              }
              return permitido;
            })
        .when(filtroVoz)
        .permite(any(), any(), any());

    doAnswer(
            inv -> {
              Registro reg = inv.getArgument(0);
              if (reg.conta().equals(dora.id()) && armarTrocaEpoch.compareAndSet(true, false)) {
                assertThat(liberarEnvelope.await(5, TimeUnit.SECONDS)).isTrue();
              }
              return inv.callRealMethod();
            })
        .when(streamsRepo)
        .situacao(any());

    chamadas.sinalizar(
        v2.chamadaId(), sessao(carla), clienteCarla, 1, new SinalDeVoz.Candidato(null));

    assertThat(filtroPassou.await(5, TimeUnit.SECONDS)).isTrue();
    streamsRepo.encerrar(dora.id());
    liberarEnvelope.countDown();

    streamDora.esperarFim(sinaisAposTroca);
    assertThat(sinaisAposTroca.get()).isZero();
  }

  @Test
  void filtroDeSinalValidaMetadadosEDelegaOutrosEventos() {
    ContaDeTeste ana = criarAtivaValida();
    ContaDeTeste bia = criarAtivaValida();
    UUID conexao = conectar(ana, bia);
    UUID clienteAna = UUID.randomUUID();
    UUID clienteBia = UUID.randomUUID();

    VisaoDaChamada visao =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()), sessao(ana), clienteAna);
    chamadas.atualizar(visao.chamadaId(), sessao(bia), clienteBia, 0, AcaoDaChamada.ACEITAR);
    SessaoAtiva sessaoBia = sessao(bia);
    ContextoDeStream ctxValido =
        new ContextoDeStream(
            UUID.randomUUID(),
            UUID.randomUUID(),
            bia.id(),
            sessaoBia.id(),
            1L,
            Optional.of(clienteBia));

    FiltroDeEventoEfemero filtro = filtroVoz;
    assertThat(filtro.permite(ctxValido, "fila.marcador", "{}")).isTrue();
    assertThat(
            filtro.permite(
                ctxValido,
                "voz.sinal",
                json.writeValueAsString(
                    Map.of(
                        "chamadaId",
                        visao.chamadaId(),
                        "negociacao",
                        1,
                        "candidato",
                        Map.of("candidate", "x")))))
        .isTrue();

    // Negociação divergente -> false.
    assertThat(
            filtro.permite(
                ctxValido,
                "voz.sinal",
                json.writeValueAsString(
                    Map.of(
                        "chamadaId",
                        visao.chamadaId(),
                        "negociacao",
                        0,
                        "candidato",
                        Map.of("candidate", "x")))))
        .isFalse();

    // Cliente/sessão/conta divergentes ou JSON malformado -> false.
    assertThat(
            filtro.permite(
                new ContextoDeStream(
                    ctxValido.id(),
                    ctxValido.instancia(),
                    bia.id(),
                    sessaoBia.id(),
                    1L,
                    Optional.of(UUID.randomUUID())),
                "voz.sinal",
                json.writeValueAsString(Map.of("chamadaId", visao.chamadaId(), "negociacao", 1))))
        .isFalse();
    assertThat(filtro.permite(ctxValido, "voz.sinal", "{invalido")).isFalse();
  }

  private ContaDeTeste criarAtivaValida() {
    ContaDeTeste c = contas.criarAtiva();
    jdbc.sql(
            "update sessao set expira_em = clock_timestamp() + interval '30 days' where conta_id = :conta")
        .param("conta", c.id().valor())
        .update();
    return c;
  }

  private SessaoAtiva sessao(ContaDeTeste conta) {
    String token = conta.cookie().substring("duora_sessao=".length());
    UUID id =
        jdbc.sql("select id from sessao where token_hash = :hash")
            .param("hash", Resumos.sha256(token))
            .query(UUID.class)
            .single();
    return new SessaoAtiva(id, conta.id(), EstadoConta.ATIVA, false);
  }

  private UUID conectar(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a.id(), b.id());
    jdbc.sql(
            "insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id, :menor, :maior, clock_timestamp())")
        .param("id", id)
        .param("menor", par.menor().valor())
        .param("maior", par.maior().valor())
        .update();
    return id;
  }

  private ClienteSse abrir(ContaDeTeste conta, UUID clienteId, Map<String, String> extras)
      throws Exception {
    ClienteSse sse =
        new ClienteSse(
            URI.create("http://localhost:" + porta + "/api/eventos?clienteId=" + clienteId),
            conta.cookie(),
            extras);
    abertos.add(sse);
    return sse;
  }

  record Bloco(@Nullable String evento, @Nullable String id, @Nullable String dados) {}

  static final class ClienteSse implements AutoCloseable {
    private static final Bloco FIM = new Bloco(null, null, null);
    private final HttpClient http = HttpClient.newHttpClient();
    private final BlockingQueue<Bloco> blocos = new LinkedBlockingQueue<>();

    ClienteSse(URI uri, String cookie, Map<String, String> extras)
        throws IOException, InterruptedException {
      HttpRequest.Builder pedido =
          HttpRequest.newBuilder(uri)
              .header("Accept", "text/event-stream")
              .header("Cookie", cookie)
              .timeout(ESPERA);
      extras.forEach(pedido::header);
      HttpResponse<Stream<String>> resposta =
          http.send(pedido.build(), HttpResponse.BodyHandlers.ofLines());
      assertThat(resposta.statusCode()).isEqualTo(200);
      Thread.ofVirtual().start(() -> ler(resposta.body()));
    }

    Bloco proximo() throws InterruptedException {
      long limite = System.nanoTime() + ESPERA.toNanos();
      while (true) {
        long rest = TimeUnit.NANOSECONDS.toMillis(limite - System.nanoTime());
        Bloco b = rest > 0 ? blocos.poll(rest, TimeUnit.MILLISECONDS) : null;
        if (b == null) {
          return fail("Sem evento SSE esperado em " + ESPERA);
        }
        if (b == FIM) {
          return fail("Stream SSE encerrado antes do esperado");
        }
        if (b.evento() != null && !BATIMENTO.equals(b.evento())) {
          return b;
        }
      }
    }

    void esperarFim(AtomicInteger sinaisVistos) throws InterruptedException {
      long limite = System.nanoTime() + ESPERA.toNanos();
      while (true) {
        long rest = TimeUnit.NANOSECONDS.toMillis(limite - System.nanoTime());
        Bloco b = rest > 0 ? blocos.poll(rest, TimeUnit.MILLISECONDS) : null;
        if (b == null) {
          fail("Stream não encerrou em " + ESPERA);
        }
        if (b == FIM) {
          return;
        }
        if ("voz.sinal".equals(b.evento())) {
          sinaisVistos.incrementAndGet();
        }
      }
    }

    private void ler(Stream<String> linhas) {
      try (linhas) {
        String evento = null;
        String id = null;
        StringBuilder dados = new StringBuilder();
        var it = linhas.iterator();
        while (it.hasNext()) {
          String linha = it.next();
          if (linha.isEmpty()) {
            if (evento != null || id != null || dados.length() > 0) {
              blocos.add(new Bloco(evento, id, dados.isEmpty() ? null : dados.toString()));
            }
            evento = null;
            id = null;
            dados.setLength(0);
          } else if (linha.startsWith("event:")) {
            evento = linha.substring(6).strip();
          } else if (linha.startsWith("id:")) {
            id = linha.substring(3).strip();
          } else if (linha.startsWith("data:")) {
            if (!dados.isEmpty()) {
              dados.append('\n');
            }
            dados.append(linha.substring(5).stripLeading());
          }
        }
      } catch (RuntimeException ignored) {
      } finally {
        blocos.add(FIM);
      }
    }

    @Override
    public void close() {
      http.shutdownNow();
    }
  }
}
