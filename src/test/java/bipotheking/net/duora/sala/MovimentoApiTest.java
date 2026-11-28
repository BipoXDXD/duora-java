package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.sala.dominio.Espera;
import bipotheking.net.duora.sala.dominio.RepositorioDeEsperas;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code GET /api/fila/movimento} e a gravação das esperas pela desistência. */
class MovimentoApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 4);

  @Autowired private ContasDeTeste contas;
  @Autowired private Fila fila;
  @Autowired private Liquidez liquidez;
  @Autowired private RepositorioDeEsperas esperas;
  @Autowired private JsonMapper json;

  @BeforeEach
  void preparar() {
    liquidez.esquecer();
  }

  @Test
  void chavesExatas() throws Exception {
    ContaDeTeste lia = contas.criar("Lia", NASCIMENTO);
    cincoPareadas();

    JsonNode corpo = movimento(lia);

    assertThat(corpo.propertyNames())
        .containsExactlyInAnyOrder("esperaTipicaMinutos", "horasDePico");
  }

  @Test
  void semDadoDevolveNullEListaVazia() throws Exception {
    ContaDeTeste lia = contas.criar("Lia", NASCIMENTO);

    JsonNode corpo = movimento(lia);

    assertThat(corpo.get("esperaTipicaMinutos").isNull()).isTrue();
    assertThat(corpo.get("horasDePico").isArray()).isTrue();
    assertThat(corpo.get("horasDePico").isEmpty()).isTrue();
  }

  @Test
  void desistenciaGravaEsperaSemConta() throws Exception {
    ContaDeTeste rui = contas.criarReal("Rui", NASCIMENTO);
    fila.entrar(rui.id(), Optional.empty());
    relogio.avancar(Duration.ofMinutes(3));

    mvc.perform(delete("/api/fila").header(MesmaOrigem.CABECALHO, "1").cookie(cookieDe(rui)))
        .andExpect(status().isNoContent());

    assertThat(esperas.desde(INICIO))
        .containsExactly(new Espera(INICIO.minus(Duration.ofMinutes(3)), INICIO, false));
    assertThat(colunasDaTabela())
        .containsExactlyInAnyOrder("id", "entrou_em", "saiu_em", "pareada");
  }

  @Test
  void contaDeTesteNaoGravaEspera() throws Exception {
    ContaDeTeste lia = contas.criar("Lia", NASCIMENTO);
    fila.entrar(lia.id(), Optional.empty());
    relogio.avancar(Duration.ofMinutes(3));

    mvc.perform(delete("/api/fila").header(MesmaOrigem.CABECALHO, "1").cookie(cookieDe(lia)))
        .andExpect(status().isNoContent());

    assertThat(esperas.desde(INICIO)).isEmpty();
  }

  @Test
  void cacheDe5Min() throws Exception {
    ContaDeTeste lia = contas.criar("Lia", NASCIMENTO);
    String antes = json.writeValueAsString(movimento(lia));
    cincoPareadas();

    relogio.avancar(Duration.ofMinutes(4));
    String aos4 = json.writeValueAsString(movimento(lia));
    relogio.avancar(Duration.ofMinutes(1));
    JsonNode aos5 = movimento(lia);

    assertThat(aos4).isEqualTo(antes);
    assertThat(aos5.get("esperaTipicaMinutos").asInt()).isEqualTo(3);
  }

  @Test
  void semSessao401() throws Exception {
    mvc.perform(get("/api/fila/movimento"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
  }

  /** Cinco pareadas de 3 minutos que terminaram agora. */
  private void cincoPareadas() {
    for (int i = 0; i < 5; i++) {
      esperas.registrar(new Espera(INICIO.minus(Duration.ofMinutes(3)), INICIO, true));
    }
  }

  private JsonNode movimento(ContaDeTeste conta) throws Exception {
    String corpo =
        mvc.perform(get("/api/fila/movimento").cookie(cookieDe(conta)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(corpo);
  }

  private List<String> colunasDaTabela() {
    return jdbc.sql(
            """
            select column_name from information_schema.columns
            where table_schema = 'public' and table_name = 'espera_concluida'
            """)
        .query(String.class)
        .list();
  }

  private static Cookie cookieDe(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
