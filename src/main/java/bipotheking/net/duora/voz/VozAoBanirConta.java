package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.AoBanirConta;
import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enfileira a conta como fallback e drena o lote de cortes de voz após encerramento de encontros
 * (-900) e conexões (-700), antes da revogação das sessões.
 */
@Component
@Order(-690)
class VozAoBanirConta implements AoBanirConta {

  private final CorteDeVoz corte;

  VozAoBanirConta(CorteDeVoz corte) {
    this.corte = Objects.requireNonNull(corte);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void aoBanir(ContaId conta) {
    corte.encerrarDaContaJaAutorizada(conta);
    corte.drenarNaTransacao();
  }
}
