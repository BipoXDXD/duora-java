package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.dominio.Resposta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.moderacao.Bloqueios;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class DesfazerEBloquearApiTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private Conexoes conexoes;
  @Autowired private Bloqueios bloqueios;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private Decisoes decisoes;
  @Autowired private PrazoDeDecisao prazo;
  @Autowired private VetosDePar vetos;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private AberturaDeEncontro abertura;
  @Autowired private TransactionTemplate transacao;
  @Autowired private JsonMapper json;

  @Test
  void eventoDeBloqueioEDesfazerIgual() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste carol = contas.criarAtiva();
    UUID desfeita = inserir(ana.id(), bia.id());
    desfazer(ana, desfeita).andExpect(status().isNoContent());
    JsonNode porDesfazer = eventos(ana.id()).getFirst();
    assertThat(porDesfazer.propertyNames()).containsExactly("conexaoId");
    assertThat(eventos(bia.id())).containsExactly(porDesfazer);
    assertThat(eventos(carol.id())).isEmpty();

    UUID bloqueada = inserir(ana.id(), carol.id());
    bloqueios.bloquear(ana.id(), carol.id());
    assertThat(conexoes.ativaPorId(bloqueada, ana.id())).isEmpty();
    assertThat(eventos(carol.id())).hasSize(1);
    assertThat(eventos(carol.id()).getFirst().propertyNames())
        .containsExactlyElementsOf(porDesfazer.propertyNames());
    assertThat(eventos(carol.id()).getFirst().get("conexaoId").asString())
        .isEqualTo(bloqueada.toString());
    assertThat(versao(bloqueada)).isEqualTo(1);
  }

  @Test
  void desfazerRepetido204SemNovoEvento() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID id = inserir(ana.id(), bia.id());
    desfazer(ana, id).andExpect(status().isNoContent());
    desfazer(bia, id).andExpect(status().isNoContent());
    assertThat(eventos(ana.id())).hasSize(1);
    assertThat(eventos(bia.id())).hasSize(1);
    assertThat(versao(id)).isEqualTo(1);
  }

  @Test
  void terceiroRecebe404AntesEDepoisDaRevogacao() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste terceiro = contas.criarAtiva();
    UUID id = inserir(ana.id(), bia.id());
    desfazer(terceiro, id)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONEXAO_INEXISTENTE"));
    assertThat(conexoes.ativaPorId(id, ana.id())).isPresent();
    desfazer(ana, id).andExpect(status().isNoContent());
    desfazer(terceiro, id)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONEXAO_INEXISTENTE"));
    assertThat(eventos(terceiro.id())).isEmpty();
  }

  @Test
  void rollbackAposFlushNaoDeixaEventoNemBloqueio() {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID id = inserir(ana.id(), bia.id());
    assertThatThrownBy(() ->
            transacao.executeWithoutResult(_ -> {
              bloqueios.bloquear(ana.id(), bia.id());
              assertThat(conexoes.ativaPorId(id, ana.id())).isEmpty();
              assertThat(eventos(ana.id())).hasSize(1);
              throw new IllegalStateException("falha depois do flush e do evento durável");
            }))
        .isInstanceOf(IllegalStateException.class);
    assertThat(conexoes.ativaPorId(id, ana.id())).isPresent();
    assertThat(bloqueios.bloqueado(ana.id(), bia.id())).isFalse();
    assertThat(eventos(ana.id())).isEmpty();
    assertThat(eventos(bia.id())).isEmpty();
    assertThat(versao(id)).isZero();
  }

  @Test
  void exclusaoRevogaTodasEAvisaParceiros() {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste carol = contas.criarAtiva();
    UUID primeira = inserir(ana.id(), bia.id());
    UUID segunda = inserir(ana.id(), carol.id());
    exclusao.excluir(ana.id(), true);
    assertThat(conexoes.ativaPorId(primeira, bia.id())).isEmpty();
    assertThat(conexoes.ativaPorId(segunda, carol.id())).isEmpty();
    assertThat(eventos(bia.id())).hasSize(1);
    assertThat(eventos(carol.id())).hasSize(1);
    assertThat(versao(primeira)).isEqualTo(1);
    assertThat(versao(segunda)).isEqualTo(1);
  }

  @Test
  void decisaoPrazoBloqueioEExclusaoNaoInvertemLocks() throws Exception {
    for (String operacao : List.of("decisao", "prazo", "bloqueio", "exclusao")) {
      ContaDeTeste ana = contas.criar("Ana", LocalDate.of(1995, 3, 1));
      ContaDeTeste bia = contas.criar("Bia", LocalDate.of(1995, 3, 1));
      UUID encontro = encontroEncerrado(ana, bia);
      if (operacao.equals("prazo")) {
        relogio.avancar(Duration.ofHours(25));
      }
      AtomicInteger pid = new AtomicInteger();
      try (var executor = Executors.newSingleThreadExecutor()) {
        var futuro =
            transacao.execute(_ -> {
              abertura.travarEstado();
              int bloqueador = jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
              var tarefa =
                  executor.submit(() ->
                      transacao.executeWithoutResult(_ -> {
                        pid.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
                        switch (operacao) {
                          case "decisao" ->
                              decisoes.responder(encontro.toString(), ana.id(), Resposta.SIM);
                          case "prazo" -> prazo.executar();
                          case "bloqueio" -> bloqueios.bloquear(ana.id(), bia.id());
                          case "exclusao" -> exclusao.excluir(ana.id(), true);
                          default -> throw new AssertionError(operacao);
                        }
                      }));
              try {
                await()
                    .atMost(Duration.ofSeconds(10))
                    .until(() -> tarefa.isDone() || espera(pid.get(), bloqueador));
                assertThat(espera(pid.get(), bloqueador)).as(operacao + " espera R").isTrue();
                // R foi adquirido antes de E: a linha ainda pode ser travada sem esperar.
                assertThat(
                        jdbc.sql("select id from encontro where id = :id for update nowait")
                            .param("id", encontro)
                            .query(UUID.class)
                            .single())
                    .isEqualTo(encontro);
                if (!operacao.equals("prazo")) {
                  assertThat(
                          jdbc.sql(
                                  """
                                  select count(*) from pg_locks where pid = :pid and locktype = 'advisory'
                                    and classid = (hashtext('duora.encontros.conta:')::bigint & 4294967295)
                                    and granted
                                  """)
                              .param("pid", pid.get())
                              .query(Integer.class)
                              .single())
                      .as(operacao + " tem A antes de esperar R")
                      .isEqualTo(operacao.equals("exclusao") ? 1 : 2);
                }
                return tarefa;
              } catch (RuntimeException | AssertionError erro) {
                tarefa.cancel(true);
                throw erro;
              }
            });
        assertThat(futuro).isNotNull();
        futuro.get(10, TimeUnit.SECONDS);
      }
    }
  }

  @Test
  void bloqueioEsperaCAntesDeGravarVetoOuBloqueio() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID id = inserir(ana.id(), bia.id());
    AtomicInteger pid = new AtomicInteger();
    try (var executor = Executors.newSingleThreadExecutor()) {
      var futuro =
          transacao.execute(_ -> {
            jdbc.sql("select id from conexao where id = :id for update")
                .param("id", id)
                .query(UUID.class)
                .single();
            int bloqueador = jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
            var tarefa =
                executor.submit(() ->
                    transacao.executeWithoutResult(_ -> {
                      pid.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
                      bloqueios.bloquear(ana.id(), bia.id());
                    }));
            try {
              await()
                  .atMost(Duration.ofSeconds(10))
                  .until(() -> tarefa.isDone() || espera(pid.get(), bloqueador));
              assertThat(espera(pid.get(), bloqueador)).as("bloqueio espera C").isTrue();
              assertThat(
                      jdbc.sql(
                              """
                              select count(*) from pg_locks where pid = :pid and granted
                                and relation in ('bloqueio'::regclass, 'par_vetado'::regclass)
                                and mode = 'RowExclusiveLock'
                              """)
                          .param("pid", pid.get())
                          .query(Integer.class)
                          .single())
                  .isZero();
              return tarefa;
            } catch (RuntimeException | AssertionError erro) {
              tarefa.cancel(true);
              throw erro;
            }
          });
      assertThat(futuro).isNotNull();
      futuro.get(10, TimeUnit.SECONDS);
    }
    assertThat(conexoes.ativaPorId(id, ana.id())).isEmpty();
    assertThat(eventos(bia.id())).hasSize(1);
  }

  @Test
  void bloqueioAntesDoSimMutuoImpedeNovaConexao() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", LocalDate.of(1995, 3, 1));
    ContaDeTeste bia = contas.criar("Bia", LocalDate.of(1995, 3, 1));
    UUID encontro = encontroEncerrado(ana, bia);
    decisoes.responder(encontro.toString(), ana.id(), Resposta.SIM);
    bloqueios.bloquear(ana.id(), bia.id());
    decisoes.responder(encontro.toString(), bia.id(), Resposta.SIM);
    assertThat(conexoes.ativaEntre(ana.id(), bia.id())).isEmpty();
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.BLOQUEIO);
  }

  @Test
  void janelaConcluidaEVetoNaoReabremConexao() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", LocalDate.of(1995, 3, 1));
    ContaDeTeste bia = contas.criar("Bia", LocalDate.of(1995, 3, 1));
    UUID encontro = encontroEncerrado(ana, bia);
    decisoes.responder(encontro.toString(), ana.id(), Resposta.SIM);
    decisoes.responder(encontro.toString(), bia.id(), Resposta.SIM);
    UUID id = conexoes.ativaEntre(ana.id(), bia.id()).orElseThrow().id();
    desfazer(ana, id).andExpect(status().isNoContent());
    relogio.avancar(Duration.ofHours(25));
    prazo.executar();
    bloqueios.bloquear(ana.id(), bia.id());
    assertThat(conexoes.ativaEntre(ana.id(), bia.id())).isEmpty();
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.BLOQUEIO);
    assertThat(eventos(ana.id())).hasSize(1);
  }

  private boolean espera(int pid, int bloqueador) {
    return jdbc.sql("select :bloqueador = any(pg_blocking_pids(:pid))")
        .param("bloqueador", bloqueador)
        .param("pid", pid)
        .query(Boolean.class)
        .single();
  }

  private UUID encontroEncerrado(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String id = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar").header(MesmaOrigem.CABECALHO, "1").cookie(cookie(ana)))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar/resposta")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isNoContent());
    return UUID.fromString(id);
  }

  private ResultActions desfazer(ContaDeTeste conta, UUID id) throws Exception {
    return mvc.perform(
        delete("/api/conexoes/" + id).cookie(cookie(conta)).header(MesmaOrigem.CABECALHO, "1"));
  }

  private UUID inserir(ContaId a, ContaId b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a, b);
    jdbc.sql("insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id,:a,:b,:em)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param(
            "em", java.time.OffsetDateTime.ofInstant(relogio.instant(), java.time.ZoneOffset.UTC))
        .update();
    return id;
  }

  private long versao(UUID id) {
    return jdbc.sql("select versao from conexao where id = :id")
        .param("id", id)
        .query(Long.class)
        .single();
  }

  private List<JsonNode> eventos(ContaId conta) {
    return jdbc
        .sql(
            """
            select dados::text from evento_conta
            where conta_id = :conta and nome = 'conexao.desfeita' order by seq
            """)
        .param("conta", conta.valor())
        .query(String.class)
        .list()
        .stream()
        .map(json::readTree)
        .toList();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
