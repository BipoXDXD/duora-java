package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.PrazoDeDecisao;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Aplica {@link PrazoDeDecisao} a cada 10 minutos quando os agendamentos estão ligados. */
@Component
@ConditionalOnProperty(
    name = "duora.agendamentos.habilitados",
    havingValue = "true",
    matchIfMissing = true)
class AgendamentoDoPrazoDeDecisao {

  private final PrazoDeDecisao prazo;

  AgendamentoDoPrazoDeDecisao(PrazoDeDecisao prazo) {
    this.prazo = prazo;
  }

  @Scheduled(fixedDelay = 600_000)
  void processar() {
    prazo.executar();
  }
}
