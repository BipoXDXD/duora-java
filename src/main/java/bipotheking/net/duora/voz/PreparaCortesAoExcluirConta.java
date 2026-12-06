package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Abre a fila de cortes de voz na exclusão antes dos hooks de contextos, sem executar SQL. */
@Component
@Order(-1900)
class PreparaCortesAoExcluirConta implements AoExcluirConta {

  private final CorteDeVoz corte;

  PreparaCortesAoExcluirConta(CorteDeVoz corte) {
    this.corte = Objects.requireNonNull(corte);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void excluir(ContaId conta) {
    corte.reunirNaTransacao();
  }
}
