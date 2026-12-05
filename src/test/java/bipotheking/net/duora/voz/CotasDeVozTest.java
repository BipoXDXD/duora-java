package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Provas multi-JVM das cotas móveis compartilhadas no PostgreSQL 18 (60/10s e 20/1h). */
class CotasDeVozTest {

  private static final Instant T0 = Instant.parse("2026-12-05T14:00:00Z");

  private static JvmsDeVoz jvms;
  private static JvmsDeVoz.Contas contas;

  @BeforeAll
  static void iniciar() throws Exception {
    jvms = JvmsDeVoz.iniciarComRelogioPgControlado();
    contas = jvms.contas();
  }

  @AfterAll
  static void fechar() {
    if (jvms != null) {
      jvms.close();
    }
  }

  @BeforeEach
  void preparar() {
    jvms.limparVoz();
    jvms.definirRelogioPg(T0);
  }

  @Test
  void sinalPermite60ERecusa61Em10sAlternandoJvmsEReiniciando() throws Exception {
    for (int i = 0; i < 60; i++) {
      if (i == 30) {
        jvms.reiniciarA();
      }
      JvmsDeVoz.No no = (i % 2 == 0) ? jvms.a() : jvms.b();
      JsonNode resp = exigir(no, contas.ana(), CotasDeVoz.SINAL);
      assertThat(resp.path("permitido").asBoolean()).as("sinal #" + (i + 1)).isTrue();
    }
    assertThat(contarConsumos(contas.ana(), CotasDeVoz.SINAL)).isEqualTo(60);

    // 61ª em 9.999s -> 429 LIMITE_DE_TAXA.
    jvms.avancarRelogioPg(Duration.ofMillis(9_999));
    JsonNode recusada = exigir(jvms.b(), contas.ana(), CotasDeVoz.SINAL);
    assertThat(recusada.get("erroCodigo").asString()).isEqualTo("LIMITE_DE_TAXA");
    assertThat(recusada.get("erroTipo").asString()).isEqualTo("LIMITE");
    assertThat(recusada.get("tentarDeNovoEmSegundos").asLong()).isGreaterThanOrEqualTo(1L);
    assertThat(contarConsumos(contas.ana(), CotasDeVoz.SINAL)).isEqualTo(60);

    // Outra conta não é afetada pela cota de Ana.
    assertThat(exigir(jvms.a(), contas.bia(), CotasDeVoz.SINAL).path("permitido").asBoolean())
        .isTrue();

    // Aos 10.000s exatos, janela móvel libera.
    jvms.avancarRelogioPg(Duration.ofMillis(1));
    assertThat(exigir(jvms.a(), contas.ana(), CotasDeVoz.SINAL).path("permitido").asBoolean())
        .isTrue();
  }

  @Test
  void credenciaisPermitem20ERecusam21Em1hAlternandoJvmsEReiniciando() throws Exception {
    for (int i = 0; i < 20; i++) {
      if (i == 10) {
        jvms.reiniciarA();
      }
      JvmsDeVoz.No no = (i % 2 == 0) ? jvms.a() : jvms.b();
      JsonNode resp = exigir(no, contas.ana(), CotasDeVoz.CREDENCIAIS);
      assertThat(resp.path("permitido").asBoolean()).as("credencial #" + (i + 1)).isTrue();
    }
    assertThat(contarConsumos(contas.ana(), CotasDeVoz.CREDENCIAIS)).isEqualTo(20);

    // 21ª em 59m59.999s -> 429 LIMITE_DE_TAXA.
    jvms.avancarRelogioPg(Duration.ofHours(1).minusMillis(1));
    JsonNode recusada = exigir(jvms.a(), contas.ana(), CotasDeVoz.CREDENCIAIS);
    assertThat(recusada.get("erroCodigo").asString()).isEqualTo("LIMITE_DE_TAXA");
    assertThat(recusada.get("erroTipo").asString()).isEqualTo("LIMITE");

    // Aos 1h exatos, volta a permitir.
    jvms.avancarRelogioPg(Duration.ofMillis(1));
    assertThat(exigir(jvms.b(), contas.ana(), CotasDeVoz.CREDENCIAIS).path("permitido").asBoolean())
        .isTrue();

    // Regra desconhecida é rejeitada sem gravar consumo.
    JsonNode invalida = exigir(jvms.a(), contas.ana(), "REGRA_DESCONHECIDA");
    assertThat(invalida.path("erroCausa").asString(invalida.path("erroClasse").asString("")))
        .isEqualTo("IllegalArgumentException");
    assertThat(contarConsumos(contas.ana(), CotasDeVoz.CREDENCIAIS)).isEqualTo(21);
  }

  @Test
  void rollbackNaoConsomeCota() throws Exception {
    JsonNode r =
        jvms.a()
            .executar(
                "exigirCotaEAbandonar",
                Map.of("conta", contas.ana().valor().toString(), "regra", CotasDeVoz.CREDENCIAIS));
    assertThat(r.get("revertido").asBoolean()).isTrue();
    assertThat(contarConsumos(contas.ana(), CotasDeVoz.CREDENCIAIS)).isZero();
  }

  @Test
  void explainPlanDasConsultasDeCota() throws Exception {
    exigir(jvms.a(), contas.ana(), CotasDeVoz.SINAL);
    List<String> planoContagem =
        jvms.jdbc()
            .sql(
                """
                explain (analyze, buffers)
                select count(*), min(em) from voz_consumo_taxa
                where conta_id = :conta and regra = 'VOZ_SINAL' and em > :inicio
                """)
            .param("conta", contas.ana().valor())
            .param("inicio", T0.minusSeconds(10).atOffset(java.time.ZoneOffset.UTC))
            .query(String.class)
            .list();
    List<String> planoColeta =
        jvms.jdbc()
            .sql(
                """
                explain (analyze, buffers)
                select id from voz_consumo_taxa
                where em < :limite order by em, id limit 1000
                """)
            .param("limite", T0.minusSeconds(3600).atOffset(java.time.ZoneOffset.UTC))
            .query(String.class)
            .list();
    assertThat(String.join("\n", planoContagem)).contains("Execution Time");
    assertThat(String.join("\n", planoColeta)).contains("Execution Time");
    System.out.println("EXPLAIN cota_contagem:\n" + String.join("\n", planoContagem));
    System.out.println("EXPLAIN cota_coleta:\n" + String.join("\n", planoColeta));
  }

  private static JsonNode exigir(JvmsDeVoz.No no, ContaId conta, String regra) throws Exception {
    return no.executar("exigirCota", Map.of("conta", conta.valor().toString(), "regra", regra));
  }

  private static int contarConsumos(ContaId conta, String regra) {
    return jvms.jdbc()
        .sql("select count(*) from voz_consumo_taxa where conta_id = :conta and regra = :regra")
        .param("conta", conta.valor())
        .param("regra", regra)
        .query(Integer.class)
        .single();
  }
}
