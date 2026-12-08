package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class MetricasDaCenaControllerTest extends BancoDeTeste {

  @Autowired private MeterRegistry metricas;

  @Test
  void cargaValidaRegistraEventoEDuracaoERetorna204SemPii() throws Exception {
    double eventosAntes = contagemEventos("praia", "carga");
    long cargasAntes = contagemCargas("praia");
    double somaAntes = somaCargas("praia");

    enviar(
            "10.10.0.1",
            """
            {"cenario":"praia","evento":"carga","duracaoMs":342.5}
            """)
        .andExpect(status().isNoContent());

    assertThat(contagemEventos("praia", "carga")).isEqualTo(eventosAntes + 1.0);
    assertThat(contagemCargas("praia")).isEqualTo(cargasAntes + 1L);
    assertThat(somaCargas("praia")).isEqualTo(somaAntes + 342.5);
    exigirSemPiiNoRegistro();
  }

  @Test
  void fallbackEContextoPerdidoSemDuracaoSaoAceitosCom204() throws Exception {
    double fallbackAntes = contagemEventos("terraco", "fallback");
    double perdidoAntes = contagemEventos("praia", "contexto_perdido");

    enviar(
            "10.10.0.2",
            """
            {"cenario":"terraco","evento":"fallback"}
            """)
        .andExpect(status().isNoContent());
    enviar(
            "10.10.0.2",
            """
            {"cenario":"praia","evento":"contexto_perdido","duracaoMs":null}
            """)
        .andExpect(status().isNoContent());

    assertThat(contagemEventos("terraco", "fallback")).isEqualTo(fallbackAntes + 1.0);
    assertThat(contagemEventos("praia", "contexto_perdido")).isEqualTo(perdidoAntes + 1.0);
  }

  @Test
  void semCabecalhoMesmaOrigemRecebe403() throws Exception {
    mvc.perform(
            post("/api/metricas/cena")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"cenario":"terraco","evento":"carga","duracaoMs":10}
                    """))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ORIGEM_RECUSADA"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        """
        {"cenario":"vulcao","evento":"carga","duracaoMs":100}
        """,
        """
        {"cenario":"","evento":"carga"}
        """,
        """
        {"evento":"carga"}
        """,
        """
        {"cenario":"terraco","evento":"clique"}
        """,
        """
        {"cenario":"terraco"}
        """,
        """
        {"cenario":"terraco","evento":"carga","duracaoMs":-1}
        """,
        """
        {"cenario":"terraco","evento":"carga","duracaoMs":60001}
        """,
        """
        {"cenario":"terraco","evento":"carga","extra":"proibido"}
        """
      })
  void payloadInvalidoOuCampoExtraRecebe400ENaoCriaMetrica(String json) throws Exception {
    enviar("10.10.0.3", json).andExpect(status().isBadRequest());

    assertThat(metricas.find("duora.cena.eventos").tag("cenario", "vulcao").counters()).isEmpty();
  }

  @Test
  void acimaDe30PedidosPorMinutoDoMesmoIpRecebe429ComRetryAfter() throws Exception {
    for (int i = 0; i < 30; i++) {
      enviar(
              "10.20.0.1",
              """
              {"cenario":"terraco","evento":"carga","duracaoMs":50}
              """)
          .andExpect(status().isNoContent());
    }

    enviar(
            "10.20.0.1",
            """
            {"cenario":"terraco","evento":"carga","duracaoMs":50}
            """)
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_TAXA"))
        .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

    // Outro IP continua aceito normalmente.
    enviar(
            "10.20.0.2",
            """
            {"cenario":"terraco","evento":"carga","duracaoMs":50}
            """)
        .andExpect(status().isNoContent());
  }

  private ResultActions enviar(String ip, String json) throws Exception {
    return mvc.perform(
        post("/api/metricas/cena")
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json)
            .with(r -> {
              r.setRemoteAddr(ip);
              return r;
            }));
  }

  private double contagemEventos(String cenario, String evento) {
    Counter counter =
        metricas.find("duora.cena.eventos").tag("cenario", cenario).tag("evento", evento).counter();
    return counter == null ? 0.0 : counter.count();
  }

  private long contagemCargas(String cenario) {
    DistributionSummary summary =
        metricas.find("duora.cena.carga.ms").tag("cenario", cenario).summary();
    return summary == null ? 0L : summary.count();
  }

  private double somaCargas(String cenario) {
    DistributionSummary summary =
        metricas.find("duora.cena.carga.ms").tag("cenario", cenario).summary();
    return summary == null ? 0.0 : summary.totalAmount();
  }

  private void exigirSemPiiNoRegistro() {
    for (Meter meter : metricas.getMeters()) {
      if (meter.getId().getName().startsWith("duora.cena.")) {
        assertThat(meter.getId().getTags())
            .extracting(Tag::getKey)
            .allSatisfy(chave -> assertThat(chave).isIn("cenario", "evento"));
        assertThat(meter.getId().getTags())
            .filteredOn(tag -> "cenario".equals(tag.getKey()))
            .extracting(Tag::getValue)
            .allSatisfy(valor -> assertThat(valor).isIn("terraco", "praia"));
      }
    }
  }
}
