package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.GuardaAntesDeRevogarSessoes;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provedor único de {@link GuardaAntesDeRevogarSessoes}, delegando apenas a {@link
 * GuardasDeContas}.
 */
@Component
class GuardaDeRevogacaoDeSessoes implements GuardaAntesDeRevogarSessoes {

  private final GuardasDeContas guardas;

  GuardaDeRevogacaoDeSessoes(GuardasDeContas guardas) {
    this.guardas = Objects.requireNonNull(guardas);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void travar(ContaId conta) {
    guardas.travar(List.of(Objects.requireNonNull(conta, "conta")));
  }
}
