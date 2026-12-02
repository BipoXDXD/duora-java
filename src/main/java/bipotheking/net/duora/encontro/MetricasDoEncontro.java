package bipotheking.net.duora.encontro;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Conta encontros encerrados por motivo depois do commit da transação. */
@Component
class MetricasDoEncontro {
  private final MeterRegistry metricas;

  MetricasDoEncontro(MeterRegistry metricas) {
    this.metricas = metricas;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void aoEncerrar(EncontroEncerrado evento) {
    Counter.builder("duora.encontros.encerrados")
        .tag("motivo", evento.motivo().name())
        .register(metricas)
        .increment();
  }
}
