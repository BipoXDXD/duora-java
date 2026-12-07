package bipotheking.net.duora.piloto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.piloto.dominio.NomesDeMetricas;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class MetricasAdminApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1992, 6, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private ConfiguracaoDoPiloto configuracao;
  @Autowired private JsonMapper json;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void contaComumRecebe403ESemSessao401() throws Exception {
    ContaDeTeste comum = contas.criar("Comum", NASCIMENTO);

    mvc.perform(get("/api/admin/metricas")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/metricas").cookie(cookie(comum)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));
  }

  @Test
  void periodoDe91DiasRecebe422() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    LocalDate hoje = relogio.instant().atZone(IntervaloDeDia.FUSO).toLocalDate();

    mvc.perform(
            get("/api/admin/metricas")
                .param("de", hoje.minusDays(90).toString())
                .param("ate", hoje.toString())
                .cookie(cookie(admin)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("INTERVALO_INVALIDO"));
  }

  @Test
  void hojeCalculadoNaHoraNaoEGravadoEChavesSaoExatas() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    contas.criarReal("RealHoje", NASCIMENTO);
    contas.criar("TesteExcluida", NASCIMENTO);
    LocalDate hoje = relogio.instant().atZone(IntervaloDeDia.FUSO).toLocalDate();
    LocalDate ontem = hoje.minusDays(1);
    inserirDia(ontem, 2L, 0L, 0L, 0L);

    String corpo =
        mvc.perform(
                get("/api/admin/metricas")
                    .param("de", hoje.minusDays(6).toString())
                    .param("ate", hoje.toString())
                    .cookie(cookie(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    // Hoje não é gravado em metrica_diaria
    assertThat(
            jdbc.sql("select count(*) from metrica_diaria where dia = :hoje")
                .param("hoje", hoje)
                .query(Long.class)
                .single())
        .isZero();

    JsonNode raiz = json.readTree(corpo);
    assertThat(chaves(raiz))
        .containsExactlyInAnyOrder(
            "dias", "hoje", "totais", "avaliacao", "recomendacaoDeCapacidade");
    assertThat(raiz.get("dias")).hasSize(1);

    JsonNode diaOntem = raiz.get("dias").get(0);
    assertThat(chaves(diaOntem)).containsExactlyInAnyOrder("dia", "valores");
    assertThat(diaOntem.get("dia").asString()).isEqualTo(ontem.toString());
    assertThat(chaves(diaOntem.get("valores")))
        .containsExactlyInAnyOrderElementsOf(NomesDeMetricas.TODOS);
    assertThat(diaOntem.get("valores").get("encontros_concluidos").asLong()).isEqualTo(2L);

    JsonNode linhaHoje = raiz.get("hoje");
    assertThat(chaves(linhaHoje)).containsExactlyInAnyOrder("dia", "valores");
    assertThat(linhaHoje.get("dia").asString()).isEqualTo(hoje.toString());
    assertThat(linhaHoje.get("valores").get("contas_novas").asLong()).isEqualTo(2L);

    JsonNode totais = raiz.get("totais");
    assertThat(chaves(totais)).containsExactlyInAnyOrderElementsOf(NomesDeMetricas.TODOS);
    assertThat(totais.get("encontros_concluidos").asLong()).isEqualTo(2L);
    assertThat(totais.get("contas_novas").asLong()).isEqualTo(2L);

    JsonNode avaliacao = raiz.get("avaliacao");
    assertThat(chaves(avaliacao))
        .containsExactlyInAnyOrder(
            "resultado",
            "sugestao",
            "alertas",
            "encontrosFaltantes",
            "respostasFaltantes",
            "semanasDecorridas");
    assertThat(avaliacao.get("resultado").asString()).isEqualTo("AMOSTRA_INSUFICIENTE");
    assertThat(avaliacao.get("encontrosFaltantes").asInt()).isEqualTo(38);
    assertThat(avaliacao.get("respostasFaltantes").asInt()).isEqualTo(30);
    assertThat(raiz.get("recomendacaoDeCapacidade").isNull()).isTrue();
  }

  @Test
  void recomendaSubirCapacidadeComTresDiasDeEsperaAltaESlaSaudavel() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    configuracao.definirCapacidade(admin.id(), 3);
    LocalDate hoje = relogio.instant().atZone(IntervaloDeDia.FUSO).toLocalDate();

    for (int i = 1; i <= 3; i++) {
      inserirDia(hoje.minusDays(i), 5L, 700L, 10L, 10L);
    }

    mvc.perform(
            get("/api/admin/metricas")
                .param("de", hoje.minusDays(6).toString())
                .param("ate", hoje.toString())
                .cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.recomendacaoDeCapacidade").value(5));
  }

  private void inserirDia(
      LocalDate dia, long concluidos, long esperaMaxSeg, long resolvidas, long noPrazo) {
    OffsetDateTime agora = OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC);
    for (String nome : NomesDeMetricas.TODOS) {
      long valor =
          switch (nome) {
            case NomesDeMetricas.ENCONTROS_CONCLUIDOS -> concluidos;
            case NomesDeMetricas.ESPERA_VAGA_MAX_SEGUNDOS -> esperaMaxSeg;
            case NomesDeMetricas.DENUNCIAS_RESOLVIDAS -> resolvidas;
            case NomesDeMetricas.DENUNCIAS_NO_PRAZO -> noPrazo;
            default -> 0L;
          };
      jdbc.sql(
              """
              insert into metrica_diaria (dia, nome, valor, calculada_em)
              values (:dia, :nome, :valor, :em)
              """)
          .param("dia", dia)
          .param("nome", nome)
          .param("valor", valor)
          .param("em", agora)
          .update();
    }
  }

  private static Set<String> chaves(JsonNode node) {
    Set<String> nomes = new TreeSet<>();
    node.propertyNames().forEach(nomes::add);
    return nomes;
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
