package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.dominio.RepositorioDeLeiturasDaConexao;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

class LeituraDaConexaoApiTest extends CenarioDeChatDaConexao {

  @Autowired private EntityManager entidades;
  @Autowired private EntityManagerFactory fabrica;
  @Autowired private TransactionTemplate transacao;
  @Autowired private Conexoes conexoes;
  @Autowired private RepositorioDeLeiturasDaConexao leituras;
  @Autowired private GuardasDeContas guardas;

  @Test
  void avancoJpaConservaMarcoVersaoEInstanteEmNovoContexto() {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID outra = conectar(bia, contas.criarAtiva());
    mensagem(conexao, ana.id(), 10);
    mensagem(conexao, ana.id(), 20);
    mensagem(outra, bia.id(), 30);
    assertThat(avancarJpa(conexao, bia, 10)).isTrue();
    relogio.avancar(Duration.ofSeconds(1));
    assertThat(avancarJpa(conexao, bia, 20)).isTrue();
    Instant avancadaEm = relogio.instant();
    relogio.avancar(Duration.ofSeconds(1));
    assertThat(avancarJpa(conexao, bia, 10)).isFalse();
    assertThat(avancarJpa(conexao, bia, 20)).isFalse();
    for (long invalido : List.of(-1L, 0L, 11L, 30L)) {
      assertThatThrownBy(() -> avancarJpa(conexao, bia, invalido))
          .isInstanceOfSatisfying(
              ErroDeNegocio.class,
              erro -> assertThat(erro.codigo()).isEqualTo(CodigoConexao.MENSAGEM_INVALIDA));
    }
    try (EntityManager novo = fabrica.createEntityManager()) {
      Object leitura =
          novo.createQuery(
                  "from LeituraConexaoEntity l where l.id.conexaoId = :conexao and l.id.contaId = :conta",
                  Object.class)
              .setParameter("conexao", conexao)
              .setParameter("conta", bia.id().valor())
              .getSingleResult();
      assertThat(ReflectionTestUtils.getField(leitura, "ultimaLidaSeq")).isEqualTo(20L);
      assertThat(ReflectionTestUtils.getField(leitura, "atualizadaEm")).isEqualTo(avancadaEm);
      assertThat(ReflectionTestUtils.getField(leitura, "versao")).isEqualTo(1L);
    }
    transacao.executeWithoutResult(_ ->
        entidades
            .createNativeQuery(
                "delete from mensagem_conexao where conexao_id = :conexao and seq = 20")
            .setParameter("conexao", conexao)
            .executeUpdate());
    assertThat(marco(conexao, bia.id())).isEqualTo(20);
    assertThat(versao(conexao, bia.id())).isOne();
    assertThat(atualizadaEm(conexao, bia.id())).isEqualTo(avancadaEm);
  }

  @Test
  void avancos20E10TerminavamEm20() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    mensagem(conexao, ana.id(), 10);
    mensagem(conexao, ana.id(), 20);
    CountDownLatch avancou20 = new CountDownLatch(1);
    CountDownLatch liberar20 = new CountDownLatch(1);
    AtomicInteger primeiroPid = new AtomicInteger();
    AtomicInteger segundoPid = new AtomicInteger();
    try (var executor = Executors.newFixedThreadPool(2)) {
      var maior =
          executor.submit(() ->
              transacao.executeWithoutResult(_ -> {
                primeiroPid.set(pid());
                marcarSemExcecao(conexao, bia, 20);
                avancou20.countDown();
                aguardar(liberar20);
              }));
      try {
        assertThat(avancou20.await(10, TimeUnit.SECONDS)).isTrue();
        var menor =
            executor.submit(() ->
                transacao.executeWithoutResult(_ -> {
                  segundoPid.set(pid());
                  marcarSemExcecao(conexao, bia, 10);
                }));
        await()
            .atMost(Duration.ofSeconds(10))
            .until(() -> menor.isDone() || espera(segundoPid.get(), primeiroPid.get()));
        assertThat(segundoPid.get()).isNotEqualTo(primeiroPid.get());
        assertThat(espera(segundoPid.get(), primeiroPid.get())).isTrue();
        liberar20.countDown();
        maior.get(10, TimeUnit.SECONDS);
        menor.get(10, TimeUnit.SECONDS);
      } finally {
        liberar20.countDown();
      }
    }
    assertThat(marco(conexao, bia.id())).isEqualTo(20);
    assertThat(versao(conexao, bia.id())).isZero();
    assertThat(eventosDeLeitura(bia.id())).hasSize(1);
    assertThat(eventosDeLeitura(ana.id())).isEmpty();
  }

  @Test
  void repeticoesNaoAlteramInstanteVersaoNemPublicamEvento() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    mensagem(conexao, ana.id(), 10);
    mensagem(conexao, ana.id(), 20);
    marcar(conexao, bia, 10).andExpect(status().isNoContent());
    relogio.avancar(Duration.ofSeconds(1));
    marcar(conexao, bia, 20).andExpect(status().isNoContent());
    Instant avancadaEm = relogio.instant();
    relogio.avancar(Duration.ofSeconds(1));
    marcar(conexao, bia, 10).andExpect(status().isNoContent());
    marcar(conexao, bia, 20).andExpect(status().isNoContent());

    assertThat(marco(conexao, bia.id())).isEqualTo(20);
    assertThat(versao(conexao, bia.id())).isOne();
    assertThat(atualizadaEm(conexao, bia.id())).isEqualTo(avancadaEm);
    assertThat(eventosDeLeitura(bia.id())).hasSize(2);
    assertThat(eventosDeLeitura(ana.id())).isEmpty();
  }

  @Test
  void seqAlheio422SemAlterar() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID outra = conectar(bia, contas.criarAtiva());
    mensagem(conexao, ana.id(), 10);
    mensagem(outra, bia.id(), 20);
    marcar(conexao, bia, 10).andExpect(status().isNoContent());
    for (long invalido : List.of(-1L, 0L, 11L, 20L)) {
      marcar(conexao, bia, invalido)
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.codigo").value("MENSAGEM_INVALIDA"));
    }
    assertThat(marco(conexao, bia.id())).isEqualTo(10);
    assertThat(versao(conexao, bia.id())).isZero();
    assertThat(atualizadaEm(conexao, bia.id())).isEqualTo(INICIO);
    assertThat(eventosDeLeitura(bia.id())).hasSize(1);
    assertThat(contar("leitura_conexao")).isOne();
  }

  @Test
  void terceiroEConexaoRevogadaNaoAlteramMarco() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    mensagem(conexao, ana.id(), 10);
    marcar(conexao, contas.criarAtiva(), 10).andExpect(status().isNotFound());
    assertThat(conexoes.desfazer(conexao, ana.id())).isTrue();
    marcar(conexao, bia, 10).andExpect(status().isNotFound());
    assertThat(contar("leitura_conexao")).isZero();
    assertThat(eventosDeLeitura(bia.id())).isEmpty();
  }

  @Test
  void rollbackDaLeituraNaoDeixaMarcoNemEvento() {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    mensagem(conexao, ana.id(), 10);
    transacao.executeWithoutResult(status -> {
      marcarSemExcecao(conexao, bia, 10);
      status.setRollbackOnly();
    });
    assertThat(contar("leitura_conexao")).isZero();
    assertThat(eventosDeLeitura(bia.id())).isEmpty();
    assertThat(espia.acordadas()).isEmpty();
  }

  @Test
  void apagarMensagemLidaPreservaMarcoSemForeignKeyParaMensagem() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    mensagem(conexao, ana.id(), 10);
    mensagem(conexao, ana.id(), 20);
    marcar(conexao, bia, 10).andExpect(status().isNoContent());
    transacao.executeWithoutResult(_ ->
        entidades
            .createNativeQuery(
                "delete from mensagem_conexao where conexao_id = :conexao and seq = 10")
            .setParameter("conexao", conexao)
            .executeUpdate());
    assertThat(marco(conexao, bia.id())).isEqualTo(10);
    marcar(conexao, bia, 20).andExpect(status().isNoContent());
    assertThat(marco(conexao, bia.id())).isEqualTo(20);
    assertThat(versao(conexao, bia.id())).isOne();
  }

  @Test
  void soAbasDoReceptorRecebemEvento() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    mensagem(conexao, ana.id(), 10);
    espia.conectar(ana.id());
    espia.conectar(bia.id());
    marcar(conexao, bia, 10).andExpect(status().isNoContent());

    assertThat(espia.acordadas()).containsExactly(bia.id());
    assertThat(eventosDeLeitura(ana.id())).isEmpty();
    List<JsonNode> eventos = eventosDeLeitura(bia.id());
    assertThat(eventos).hasSize(1);
    assertThat(eventos.getFirst().size()).isEqualTo(2);
    assertThat(eventos.getFirst().get("conexaoId").asString()).isEqualTo(conexao.toString());
    assertThat(eventos.getFirst().get("ate").asLong()).isEqualTo(10);
  }

  @Test
  void naoLidasIgnoraMensagensProprias() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    mensagem(conexao, ana.id(), 10);
    mensagem(conexao, bia.id(), 20);
    mensagem(conexao, ana.id(), 30);
    listar(bia).andExpect(status().isOk()).andExpect(jsonPath("$[0].naoLidas").value(2));
    listar(ana).andExpect(status().isOk()).andExpect(jsonPath("$[0].naoLidas").value(1));
    marcar(conexao, bia, 10).andExpect(status().isNoContent());
    listar(bia).andExpect(status().isOk()).andExpect(jsonPath("$[0].naoLidas").value(1));
    marcar(conexao, bia, 20).andExpect(status().isNoContent());
    listar(bia).andExpect(status().isOk()).andExpect(jsonPath("$[0].naoLidas").value(1));
    listar(ana).andExpect(status().isOk()).andExpect(jsonPath("$[0].naoLidas").value(1));
  }

  @Test
  void novoContextoConservaMarcoEContagem() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    mensagem(conexao, ana.id(), 10);
    mensagem(conexao, ana.id(), 20);
    marcar(conexao, bia, 10).andExpect(status().isNoContent());
    try (EntityManager novo = fabrica.createEntityManager()) {
      Object leitura =
          novo.createQuery(
                  "from LeituraConexaoEntity l where l.id.conexaoId = :conexao and l.id.contaId = :conta",
                  Object.class)
              .setParameter("conexao", conexao)
              .setParameter("conta", bia.id().valor())
              .getSingleResult();
      assertThat(ReflectionTestUtils.getField(leitura, "ultimaLidaSeq")).isEqualTo(10L);
      assertThat(ReflectionTestUtils.getField(leitura, "atualizadaEm")).isEqualTo(INICIO);
      assertThat(ReflectionTestUtils.getField(leitura, "versao")).isEqualTo(0L);
    }
    listar(bia).andExpect(status().isOk()).andExpect(jsonPath("$[0].naoLidas").value(1));
  }

  private void mensagem(UUID conexao, ContaId autor, long seq) {
    transacao.executeWithoutResult(_ ->
        entidades
            .createNativeQuery(
                """
                insert into mensagem_conexao(id,conexao_id,seq,autor,tipo,texto,criada_em)
                overriding system value values (:id,:conexao,:seq,:autor,'TEXTO','mensagem',:em)
                """)
            .setParameter("id", UUID.randomUUID())
            .setParameter("conexao", conexao)
            .setParameter("seq", seq)
            .setParameter("autor", autor.valor())
            .setParameter("em", relogio.instant())
            .executeUpdate());
  }

  private boolean avancarJpa(UUID conexao, ContaDeTeste conta, long ate) {
    return Boolean.TRUE.equals(
        transacao.execute(_ -> {
          Conexao preliminar = conexoes.ativaPorId(conexao, conta.id()).orElseThrow();
          guardas.travar(List.of(preliminar.par().menor(), preliminar.par().maior()));
          conexoes.exigirAtivaParaAtualizar(conexao, conta.id());
          return leituras.avancar(conexao, conta.id(), ate, relogio.instant());
        }));
  }

  private ResultActions marcar(UUID conexao, ContaDeTeste conta, long ate) throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/lidas", conexao)
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("ate", ate))));
  }

  private void marcarSemExcecao(UUID conexao, ContaDeTeste conta, long ate) {
    try {
      marcar(conexao, conta, ate).andExpect(status().isNoContent());
    } catch (Exception erro) {
      throw new AssertionError(erro);
    }
  }

  private ResultActions listar(ContaDeTeste conta) throws Exception {
    return mvc.perform(get("/api/conexoes").cookie(cookie(conta)));
  }

  private long marco(UUID conexao, ContaId conta) {
    return jdbc.sql(
            "select ultima_lida_seq from leitura_conexao where conexao_id = :conexao and conta_id = :conta")
        .param("conexao", conexao)
        .param("conta", conta.valor())
        .query(Long.class)
        .single();
  }

  private long versao(UUID conexao, ContaId conta) {
    return jdbc.sql(
            "select versao from leitura_conexao where conexao_id = :conexao and conta_id = :conta")
        .param("conexao", conexao)
        .param("conta", conta.valor())
        .query(Long.class)
        .single();
  }

  private Instant atualizadaEm(UUID conexao, ContaId conta) {
    return jdbc.sql(
            "select atualizada_em from leitura_conexao where conexao_id = :conexao and conta_id = :conta")
        .param("conexao", conexao)
        .param("conta", conta.valor())
        .query(java.time.OffsetDateTime.class)
        .single()
        .toInstant();
  }

  private List<JsonNode> eventosDeLeitura(ContaId conta) {
    return jdbc
        .sql(
            "select dados::text from evento_conta where nome = 'chat.conexao.lida' and conta_id = :conta order by seq")
        .param("conta", conta.valor())
        .query(String.class)
        .list()
        .stream()
        .map(json::readTree)
        .toList();
  }

  private int pid() {
    return jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
  }

  private boolean espera(int pid, int bloqueador) {
    return jdbc.sql("select :bloqueador = any(pg_blocking_pids(:pid))")
        .param("bloqueador", bloqueador)
        .param("pid", pid)
        .query(Boolean.class)
        .single();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", conta.cookie().substring("duora_sessao=".length()));
  }

  private static void aguardar(CountDownLatch barreira) {
    try {
      assertThat(barreira.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException erro) {
      Thread.currentThread().interrupt();
      throw new AssertionError(erro);
    }
  }
}
