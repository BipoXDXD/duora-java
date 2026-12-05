package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enfileira a conta como fallback e drena o lote de cortes de voz após todas as conexões (-700) e
 * antes de metadados (-680), chat (-650) e revogação final de sessões.
 */
@Component
@Order(-690)
class VozAoExcluirConta implements AoExcluirConta {

  private final CorteDeVoz corte;

  VozAoExcluirConta(CorteDeVoz corte) {
    this.corte = Objects.requireNonNull(corte);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void excluir(ContaId conta) {
    corte.encerrarDaContaJaAutorizada(conta);
    corte.drenarNaTransacao();
  }
}
