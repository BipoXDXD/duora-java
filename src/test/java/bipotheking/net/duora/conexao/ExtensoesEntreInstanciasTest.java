package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import tools.jackson.databind.JsonNode;

/** Rascunho: depende da fábrica test-only comAvisos e controlar, promovidas após N6 selado. */
@Execution(ExecutionMode.SAME_THREAD)
class ExtensoesEntreInstanciasTest {
  private static JvmsDeConexao jvms;

  @BeforeAll
  static void iniciar() throws Exception {
    jvms = JvmsDeConexao.comAvisos();
  }

  @AfterAll
  static void fechar() {
    if (jvms != null) jvms.close();
  }

  @Test
  void preferenciasESseProprioPersistemNoReinicioSemAlterarParceiro() throws Exception {
    var c = jvms.cenario(0);
    try (var proprio = new SseDaConexao(jvms.b().uri("/api/eventos"), c.ana().cookie())) {
      assertThat(
              jvms.a()
                  .pedir(
                      "POST", "/api/conexoes/" + c.conexao() + "/ocultar", c.ana().cookie(), null)
                  .codigo())
          .isEqualTo(204);
      JsonNode evento = proprio.evento("conexao.preferencias");
      assertThat(evento.propertyNames()).containsExactly("conexaoId");
      assertThat(evento.get("conexaoId").asString()).isEqualTo(c.conexao().toString());
      assertThat(
              jvms.a()
                  .pedir(
                      "PUT",
                      "/api/conexoes/" + c.conexao() + "/avisos",
                      c.ana().cookie(),
                      Map.of("ativos", false))
                  .codigo())
          .isEqualTo(204);
      assertThat(
              jvms.jdbc()
                  .sql(
                      "select count(*) from evento_conta where conta_id=:conta and nome='conexao.preferencias'")
                  .param("conta", c.bia().id().valor())
                  .query(Integer.class)
                  .single())
          .isZero();
      jvms.reiniciarA();
      JsonNode propria = resumo(jvms.a(), c.conexao(), c.ana().cookie(), true);
      assertThat(propria.get("oculta").asBoolean()).isTrue();
      assertThat(propria.get("avisos").asBoolean()).isFalse();
      JsonNode parceira = resumo(jvms.b(), c.conexao(), c.bia().cookie(), false);
      assertThat(parceira.get("oculta").asBoolean()).isFalse();
      assertThat(parceira.get("avisos").asBoolean()).isTrue();
    }
  }

  @Test
  void textoEConviteProduzemIntencoesSemTextoNaOutbox() throws Exception {
    var c = jvms.cenario(1);
    JsonNode texto = enviar(c, "TEXTO");
    JsonNode convite = enviar(c, "CONVITE");
    assertThat(texto.get("tipo").asString()).isEqualTo("TEXTO");
    assertThat(convite.get("tipo").asString()).isEqualTo("CONVITE");
    assertThat(
            jvms.jdbc()
                .sql(
                    "select count(*) from aviso_conversa_intencao where destino=:destino and conexao_id=:conexao and tipo='MENSAGEM'")
                .param("destino", c.bia().id().valor())
                .param("conexao", c.conexao())
                .query(Integer.class)
                .single())
        .isEqualTo(2);
    List<String> cargas =
        jvms.jdbc()
            .sql(
                "select carga::text from outbox where titular=:titular and tipo='aviso-de-conversa'")
            .param("titular", "push:" + c.bia().id().valor())
            .query(String.class)
            .list();
    assertThat(cargas).hasSize(2);
    for (String carga : cargas) {
      JsonNode referencia =
          tools.jackson.databind.json.JsonMapper.builder().build().readTree(carga);
      assertThat(referencia.propertyNames()).containsExactly("intencaoId");
    }
  }

  @Test
  void claimVencidoNoReinicioNaoAceitaConclusaoDoTokenAntigo() throws Exception {
    var c = jvms.cenario(2);
    inscrever(c.bia().id().valor());
    UUID id = intencao(enviar(c, "TEXTO"));
    JsonNode antigo = jvms.a().controlar("claim", Map.of("intencao", id));
    assertThat(antigo.get("situacao").asString()).isEqualTo("RESERVADO");
    UUID tokenAntigo = UUID.fromString(antigo.get("reserva").get("token").asString());
    JsonNode autorizada =
        jvms.a().controlar("autorizar", Map.of("intencao", id, "token", tokenAntigo));
    assertThat(autorizada.get("situacao").asString()).isEqualTo("LIBERADO");
    UUID tentativaAntiga = UUID.fromString(autorizada.get("tentativaId").asString());
    assertThat(
            jvms.a()
                .controlar(
                    "permissao",
                    Map.of("intencao", id, "token", tokenAntigo, "tentativa", tentativaAntiga))
                .asBoolean())
        .isTrue();
    jvms.reiniciarA();
    assertThat(jvms.b().controlar("claim", Map.of("intencao", id)).get("situacao").asString())
        .isEqualTo("OCUPADO");
    ajustarAgora(agora().plusSeconds(30));
    JsonNode novo = jvms.b().controlar("claim", Map.of("intencao", id));
    assertThat(novo.get("situacao").asString()).isEqualTo("RESERVADO");
    UUID tokenNovo = UUID.fromString(novo.get("reserva").get("token").asString());
    assertThat(tokenNovo.equals(tokenAntigo)).isFalse();
    assertThat(
            jvms.a()
                .controlar(
                    "concluir",
                    Map.of(
                        "intencao",
                        id,
                        "token",
                        tokenAntigo,
                        "tentativa",
                        tentativaAntiga,
                        "resultado",
                        "ENTREGUE"))
                .asBoolean())
        .isFalse();
  }

  @Test
  void cadenciaCompartilhadaRecusaNoveCinquentaENoveEAutorizaDezAposReinicio() throws Exception {
    var c = jvms.cenario(3);
    inscrever(c.bia().id().valor());
    enviar(c, "TEXTO");
    jvms.a().controlar("despachar", Map.of());
    assertThat(entregas(c.bia().id().valor())).isEqualTo(1);
    Instant primeira = agora();
    enviar(c, "TEXTO");
    jvms.reiniciarA();
    ajustarAgora(primeira.plusSeconds(599));
    jvms.b().controlar("despachar", Map.of());
    assertThat(entregas(c.bia().id().valor())).isEqualTo(1);
    ajustarAgora(primeira.plusSeconds(600));
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var a = executor.submit(() -> jvms.a().controlar("despachar", Map.of()));
      var b = executor.submit(() -> jvms.b().controlar("despachar", Map.of()));
      a.get(20, TimeUnit.SECONDS);
      b.get(20, TimeUnit.SECONDS);
    }
    assertThat(entregas(c.bia().id().valor())).isEqualTo(2);
    for (String carga :
        jvms.jdbc()
            .sql("select carga::text from fixture_push_entrega where destino=:destino")
            .param("destino", c.bia().id().valor())
            .query(String.class)
            .list()) {
      JsonNode payload = tools.jackson.databind.json.JsonMapper.builder().build().readTree(carga);
      assertThat(payload.propertyNames()).containsExactlyInAnyOrder("tipo", "conexaoId");
      assertThat(payload.get("tipo").asString()).isEqualTo("mensagem");
      assertThat(payload.get("conexaoId").asString()).isEqualTo(c.conexao().toString());
    }
  }

  @Test
  void sseAbertoEmBDepoisDoClaimImpedeRedeEmA() throws Exception {
    var c = jvms.cenario(4);
    inscrever(c.bia().id().valor());
    UUID id = intencao(enviar(c, "TEXTO"));
    JsonNode claim = jvms.a().controlar("claim", Map.of("intencao", id));
    UUID token = UUID.fromString(claim.get("reserva").get("token").asString());
    try (var sse = new SseDaConexao(jvms.b().uri("/api/eventos"), c.bia().cookie())) {
      JsonNode novaMensagem = enviar(c, "TEXTO");
      JsonNode referencia = sse.evento("chat.conexao.mensagem");
      assertThat(referencia.get("mensagemId").asString())
          .isEqualTo(novaMensagem.get("id").asString());
      JsonNode autorizacao =
          jvms.a().controlar("autorizar", Map.of("intencao", id, "token", token));
      assertThat(autorizacao.get("situacao").asString()).isEqualTo("TERMINAL");
      jvms.a().controlar("despachar", Map.of());
      assertThat(entregas(c.bia().id().valor())).isZero();
    }
  }

  @Test
  void quotaDiariaEPendenciaNaoSeRepetemEntreJvmsENoReinicio() throws Exception {
    var c = jvms.cenario(5);
    inscrever(c.bia().id().valor());
    // Futuro em 19h local, sem depender do dia/horário do host nem esperar 24h.
    Instant dezenove =
        agora()
            .atOffset(ZoneOffset.UTC)
            .plusDays(2)
            .toLocalDate()
            .atTime(22, 0)
            .toInstant(ZoneOffset.UTC);
    ajustarAgora(dezenove);
    Map<String, Object> args =
        Map.of(
            "destino",
            c.bia().id().valor(),
            "pendencias",
            List.of(Map.of("conexaoId", c.conexao(), "id", "P:" + c.conexao())));
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var a = executor.submit(() -> jvms.a().controlar("reservar-lembrete", args).asBoolean());
      var b = executor.submit(() -> jvms.b().controlar("reservar-lembrete", args).asBoolean());
      assertThat((a.get(20, TimeUnit.SECONDS) ? 1 : 0) + (b.get(20, TimeUnit.SECONDS) ? 1 : 0))
          .isEqualTo(1);
    }
    jvms.reiniciarA();
    assertThat(jvms.a().controlar("reservar-lembrete", args).asBoolean()).isFalse();
    assertThat(
            jvms.jdbc()
                .sql("select count(*) from lembrete_conversa_dia where destino=:destino")
                .param("destino", c.bia().id().valor())
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    assertThat(
            jvms.jdbc()
                .sql("select count(*) from lembrete_conversa_cobertura where destino=:destino")
                .param("destino", c.bia().id().valor())
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  private static JsonNode enviar(ConexoesDeTeste.Cenario c, String tipo) throws Exception {
    boolean convite = tipo.equals("CONVITE");
    var resposta =
        jvms.a()
            .pedir(
                "POST",
                "/api/conexoes/" + c.conexao() + (convite ? "/convites" : "/mensagens"),
                c.ana().cookie(),
                convite
                    ? Map.of("cenario", "terraco")
                    : Map.of("texto", "Texto privado da fixture"),
                Map.of("Idempotency-Key", "e5-" + UUID.randomUUID()));
    assertThat(resposta.codigo()).isEqualTo(201);
    return resposta.json();
  }

  private static UUID intencao(JsonNode mensagem) {
    return jvms.jdbc()
        .sql("select id from aviso_conversa_intencao where mensagem_id=:mensagem")
        .param("mensagem", UUID.fromString(mensagem.get("id").asString()))
        .query(UUID.class)
        .single();
  }

  private static int entregas(UUID destino) {
    return jvms.jdbc()
        .sql("select count(*) from fixture_push_entrega where destino=:destino")
        .param("destino", destino)
        .query(Integer.class)
        .single();
  }

  private static void inscrever(UUID conta) {
    jvms.jdbc()
        .sql(
            "insert into push_inscricao(id,conta_id,endpoint,p256dh,auth,criada_em,atualizada_em) values (:id,:conta,:endpoint,'fixture-publica','fixture-auth',:agora,:agora)")
        .param("id", UUID.randomUUID())
        .param("conta", conta)
        .param(
            "endpoint",
            "https://updates.push.services.mozilla.com/wpush/v2/fixture-" + UUID.randomUUID())
        .param("agora", agora().atOffset(ZoneOffset.UTC))
        .update();
  }

  private static Instant agora() {
    return jvms.jdbc()
        .sql("select agora from fixture_aviso_relogio where id")
        .query(OffsetDateTime.class)
        .single()
        .toInstant();
  }

  private static void ajustarAgora(Instant instante) {
    assertThat(
            jvms.jdbc()
                .sql("update fixture_aviso_relogio set agora=:agora where id")
                .param("agora", instante.atOffset(ZoneOffset.UTC))
                .update())
        .isEqualTo(1);
  }

  private static JsonNode resumo(NoDaConexao no, UUID id, String cookie, boolean ocultas)
      throws Exception {
    var resposta =
        no.pedir("GET", "/api/conexoes" + (ocultas ? "?ocultas=true" : ""), cookie, null);
    assertThat(resposta.codigo()).isEqualTo(200);
    for (JsonNode item : resposta.json())
      if (item.get("id").asString().equals(id.toString())) return item;
    throw new AssertionError("Conexão esperada ausente");
  }
}
