package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.AoBanirConta;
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
 * Abre a coleta de cortes de voz e de eventos no banimento de conta antes do encerramento de
 * encontros, participando da coleta externa quando houver.
 */
@Component
@Order(-1900)
class PreparaCortesAoBanirConta implements AoBanirConta {

  private final CorteDeVoz corte;
  private final CanalDeEventos canal;

  PreparaCortesAoBanirConta(CorteDeVoz corte, CanalDeEventos canal) {
    this.corte = Objects.requireNonNull(corte);
    this.canal = Objects.requireNonNull(canal);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void aoBanir(ContaId conta) {
    corte.reunirNaTransacao();
    canal.reunirNaTransacao();
    if (TransactionSynchronizationManager.isSynchronizationActive() && !emBanimento(conta)) {
      TransactionSynchronizationManager.registerSynchronization(new MarcadorDeBanimento(conta));
    }
  }

  static boolean emBanimento(ContaId conta) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      return false;
    }
    return TransactionSynchronizationManager.getSynchronizations().stream()
        .filter(MarcadorDeBanimento.class::isInstance)
        .map(MarcadorDeBanimento.class::cast)
        .anyMatch(m -> m.conta.equals(conta));
  }

  private static final class MarcadorDeBanimento implements TransactionSynchronization {

    private final ContaId conta;

    MarcadorDeBanimento(ContaId conta) {
      this.conta = conta;
    }
  }
}
