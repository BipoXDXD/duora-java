package bipotheking.net.duora.web;

import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Recebe telemetria anônima do motor 3D ({@code carga}, {@code fallback}, {@code contexto_perdido})
 * sem PII, validada contra o {@link CatalogoDeCenarios} e protegida por limite de taxa por IP e
 * pela verificação {@link MesmaOrigem}.
 */
@RestController
class MetricasDaCenaController {

  static final String LIMITE_POR_IP = "metricas-cena-ip";
  private static final double MAXIMO_DURACAO_MS = 60_000.0;
  private static final Logger LOG = LoggerFactory.getLogger(MetricasDaCenaController.class);

  private final CatalogoDeCenarios catalogo;
  private final LimiteDeTaxa limiteDeTaxa;
  private final OrigemDaRequisicao origem;
  private final MeterRegistry metricas;

  MetricasDaCenaController(
      CatalogoDeCenarios catalogo,
      LimiteDeTaxa limiteDeTaxa,
      OrigemDaRequisicao origem,
      MeterRegistry metricas) {
    this.catalogo = catalogo;
    this.limiteDeTaxa = limiteDeTaxa;
    this.origem = origem;
    this.metricas = metricas;
  }

  record MetricaDaCenaJson(
      @Nullable String cenario, @Nullable String evento, @Nullable Double duracaoMs) {
    @Override
    public String toString() {
      return "MetricaDaCenaJson[cenario=***, evento=***, duracaoMs=***]";
    }
  }

  @PostMapping("/api/metricas/cena")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void registrar(@RequestBody MetricaDaCenaJson corpo, HttpServletRequest request) {
    limiteDeTaxa.consumirPorIp(LIMITE_POR_IP, origem.de(request).ip());
    Cenario cenario =
        Optional.ofNullable(corpo.cenario())
            .flatMap(catalogo::porId)
            .orElseThrow(
                () -> new ErroDeNegocio(CodigoWeb.REQUISICAO_INVALIDA, "Cenário inválido."));
    String evento = validarEvento(corpo.evento());
    Double duracaoMs = corpo.duracaoMs();
    if (duracaoMs != null
        && (!Double.isFinite(duracaoMs) || duracaoMs < 0.0 || duracaoMs > MAXIMO_DURACAO_MS)) {
      throw new ErroDeNegocio(CodigoWeb.REQUISICAO_INVALIDA, "Duração inválida.");
    }

    Counter.builder("duora.cena.eventos")
        .tag("cenario", cenario.id())
        .tag("evento", evento)
        .register(metricas)
        .increment();
    if ("carga".equals(evento) && duracaoMs != null) {
      DistributionSummary.builder("duora.cena.carga.ms")
          .baseUnit("milliseconds")
          .tag("cenario", cenario.id())
          .register(metricas)
          .record(duracaoMs);
    }
    if (!"carga".equals(evento)) {
      LOG.warn("Evento de cena 3D degradada (cenario={}, evento={})", cenario.id(), evento);
    }
  }

  private static String validarEvento(@Nullable String evento) {
    if (evento == null) {
      throw new ErroDeNegocio(CodigoWeb.REQUISICAO_INVALIDA, "Evento inválido.");
    }
    return switch (evento) {
      case "carga" -> "carga";
      case "fallback" -> "fallback";
      case "contexto_perdido" -> "contexto_perdido";
      default -> throw new ErroDeNegocio(CodigoWeb.REQUISICAO_INVALIDA, "Evento inválido.");
    };
  }
}
