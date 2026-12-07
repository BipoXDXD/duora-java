package bipotheking.net.duora.encontro;

import bipotheking.net.duora.sala.CenarioSorteado;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Registra contadores Micrometer de encontros por cenário e motivo, sem PII. */
@Component
class MetricasDoEncontro {
  private final MeterRegistry metricas;

  MetricasDoEncontro(MeterRegistry metricas) {
    this.metricas = metricas;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void aoCriar(EncontroCriado evento) {
    Counter.builder("duora.encontros.criados")
        .tag("cenario", evento.cenarioId())
        .register(metricas)
        .increment();
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void aoSortear(CenarioSorteado evento) {
    Counter.builder("duora.encontros.sorteados")
        .tag("cenario", evento.cenarioId())
        .register(metricas)
        .increment();
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void aoEncerrar(EncontroEncerrado evento) {
    Counter.builder("duora.encontros.encerrados")
        .tag("motivo", evento.motivo().name())
        .tag("cenario", evento.cenarioId())
        .register(metricas)
        .increment();
  }
}
