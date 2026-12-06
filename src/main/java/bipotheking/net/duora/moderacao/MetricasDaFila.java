package bipotheking.net.duora.moderacao;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * Expõe gauges Micrometer da fila de moderação com cache em memória de 30 s para evitar múltiplas
 * consultas ao banco numa mesma coleta do actuator.
 */
@Component
public class MetricasDaFila {

  private static final Duration TTL_CACHE = Duration.ofSeconds(30);

  private final ResumoDaFila resumo;
  private final Clock relogio;
  private final AtomicReference<CacheEstado> cache = new AtomicReference<>();
  private final Object trava = new Object();

  MetricasDaFila(ResumoDaFila resumo, Clock relogio, MeterRegistry metricas) {
    this.resumo = Objects.requireNonNull(resumo, "resumo");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
    Objects.requireNonNull(metricas, "metricas");

    Gauge.builder("duora.moderacao.pendentes", this, m -> m.estado().p0Pendentes())
        .tag("severidade", "p0")
        .description("Denúncias P0 pendentes na fila de moderação")
        .strongReference(true)
        .register(metricas);
    Gauge.builder("duora.moderacao.pendentes", this, m -> m.estado().p1Pendentes())
        .tag("severidade", "p1")
        .description("Denúncias P1 pendentes na fila de moderação")
        .strongReference(true)
        .register(metricas);
    Gauge.builder("duora.moderacao.pendentes", this, m -> m.estado().p2Pendentes())
        .tag("severidade", "p2")
        .description("Denúncias P2 pendentes na fila de moderação")
        .strongReference(true)
        .register(metricas);
    Gauge.builder("duora.moderacao.fotos.pendentes", this, m -> m.estado().fotosPendentes())
        .description("Fotos de perfil pendentes de moderação")
        .strongReference(true)
        .register(metricas);
    Gauge.builder("duora.moderacao.recursos.pendentes", this, m -> m.estado().recursosPendentes())
        .description("Pedidos de recurso contra banimento aguardando decisão")
        .strongReference(true)
        .register(metricas);
    Gauge.builder(
            "duora.moderacao.denuncias_publicas.pendentes",
            this,
            m -> m.estado().denunciasPublicasPendentes())
        .description("Denúncias públicas pendentes de triagem")
        .strongReference(true)
        .register(metricas);
    Gauge.builder("duora.moderacao.casos.abertos", this, m -> m.estado().casosAbertos())
        .description("Casos de abuso infantil abertos na moderação")
        .strongReference(true)
        .register(metricas);
    Gauge.builder("duora.moderacao.vencidas", this, m -> m.estado().vencidas())
        .description("Itens pendentes com SLA de moderação vencido")
        .strongReference(true)
        .register(metricas);
    Gauge.builder(
            "duora.moderacao.idade.maxima.segundos", this, MetricasDaFila::idadeMaximaSegundos)
        .description("Idade em segundos do item pendente mais antigo")
        .strongReference(true)
        .register(metricas);
  }

  private double idadeMaximaSegundos() {
    EstadoDaFila atual = estado();
    return atual
        .maisAntigaPendente()
        .map(
            maisAntiga -> Math.max(0L, Duration.between(maisAntiga, relogio.instant()).toSeconds()))
        .orElse(0L);
  }

  private EstadoDaFila estado() {
    Instant agora = relogio.instant();
    CacheEstado atual = cache.get();
    if (valido(atual, agora)) {
      return atual.estado();
    }
    synchronized (trava) {
      atual = cache.get();
      agora = relogio.instant();
      if (valido(atual, agora)) {
        return atual.estado();
      }
      EstadoDaFila novo = resumo.agora();
      cache.set(new CacheEstado(novo, agora));
      return novo;
    }
  }

  private static boolean valido(CacheEstado atual, Instant agora) {
    return atual != null
        && !agora.isBefore(atual.coletadoEm())
        && agora.isBefore(atual.coletadoEm().plus(TTL_CACHE));
  }

  private record CacheEstado(EstadoDaFila estado, Instant coletadoEm) {}
}
