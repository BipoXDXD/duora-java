package bipotheking.net.duora.encontro;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Publica mudanças de presença em tempo real dos encontros ativos via eventos efêmeros. */
@Component
class MonitorDePresenca {
  private static final Logger LOG = LoggerFactory.getLogger(MonitorDePresenca.class);

  private final Encontros encontros;

  MonitorDePresenca(Encontros encontros) {
    this.encontros = encontros;
  }

  void verificar() {
    try {
      encontros.verificarPresenca();
    } catch (RuntimeException erro) {
      LOG.warn("Falha ao verificar presença dos encontros", erro);
    }
  }

  @Component
  @ConditionalOnProperty(
      name = "duora.encontros.presenca.habilitada",
      havingValue = "true",
      matchIfMissing = true)
  static class Agendamento {
    private final MonitorDePresenca monitor;

    Agendamento(MonitorDePresenca monitor) {
      this.monitor = monitor;
    }

    @Scheduled(fixedDelayString = "${duora.encontros.presenca.intervalo:PT2S}")
    void executar() {
      monitor.verificar();
    }
  }
}
