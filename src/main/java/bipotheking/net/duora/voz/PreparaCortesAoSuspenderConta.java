package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.AoSuspenderConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.CanalDeEventos;
import java.util.Objects;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Abre a coleta de cortes de voz e de eventos na suspensão de conta antes do encerramento de
 * encontros, participando da coleta externa quando houver.
 */
@Component
@Order(-1900)
class PreparaCortesAoSuspenderConta implements AoSuspenderConta {

  private final CorteDeVoz corte;
  private final CanalDeEventos canal;

  PreparaCortesAoSuspenderConta(CorteDeVoz corte, CanalDeEventos canal) {
    this.corte = Objects.requireNonNull(corte);
    this.canal = Objects.requireNonNull(canal);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void aoSuspender(ContaId conta) {
    corte.reunirNaTransacao();
    canal.reunirNaTransacao();
    if (TransactionSynchronizationManager.isSynchronizationActive() && !emSuspensao(conta)) {
      TransactionSynchronizationManager.registerSynchronization(new MarcadorDeSuspensao(conta));
    }
  }

  static boolean emSuspensao(ContaId conta) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      return false;
    }
    return TransactionSynchronizationManager.getSynchronizations().stream()
        .filter(MarcadorDeSuspensao.class::isInstance)
        .map(MarcadorDeSuspensao.class::cast)
        .anyMatch(m -> m.conta.equals(conta));
  }

  private static final class MarcadorDeSuspensao implements TransactionSynchronization {

    private final ContaId conta;

    MarcadorDeSuspensao(ContaId conta) {
      this.conta = conta;
    }
  }
}
