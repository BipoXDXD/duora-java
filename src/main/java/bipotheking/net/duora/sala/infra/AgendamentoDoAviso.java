package bipotheking.net.duora.sala.infra;

import bipotheking.net.duora.sala.AvisoDeCompativel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Roda o aviso de compatível a cada {@code duora.push.aviso.intervalo}, contado do fim do anterior.
 * Só existe com os agendamentos e o push ligados: com o push desligado (o padrão, inclusive em
 * produção), nenhum aviso entra na outbox. Desligado nos testes, que chamam {@link
 * AvisoDeCompativel#executar()} direto.
 */
@Component
@ConditionalOnProperty(
    name = "duora.agendamentos.habilitados",
    havingValue = "true",
    matchIfMissing = true)
@ConditionalOnProperty(name = "duora.push.habilitado", havingValue = "true")
class AgendamentoDoAviso {

  private final AvisoDeCompativel aviso;

  AgendamentoDoAviso(AvisoDeCompativel aviso) {
    this.aviso = aviso;
  }

  @Scheduled(fixedDelayString = "${duora.push.aviso.intervalo}")
  void avisar() {
    aviso.executar();
  }
}
