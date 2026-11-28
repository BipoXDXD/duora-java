package bipotheking.net.duora.sala.infra;

import bipotheking.net.duora.sala.CicloDePareamento;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Roda o ciclo de pareamento a cada {@code duora.pareamento.ciclo}, contado do fim do anterior.
 * Desligado nos testes, que chamam {@link CicloDePareamento#executar()} direto.
 */
@Component
@ConditionalOnProperty(
    name = "duora.agendamentos.habilitados",
    havingValue = "true",
    matchIfMissing = true)
class AgendamentoDoPareamento {

  private final CicloDePareamento ciclo;

  AgendamentoDoPareamento(CicloDePareamento ciclo) {
    this.ciclo = ciclo;
  }

  @Scheduled(fixedDelayString = "${duora.pareamento.ciclo}")
  void parear() {
    ciclo.executar();
  }
}
