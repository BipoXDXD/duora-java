package bipotheking.net.duora.conta;

import bipotheking.net.duora.conta.dominio.RepositorioDeContas;
import java.time.Clock;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Suspende uma conta imediatamente, revoga todas as sessões e publica {@link ContaSuspensa} na
 * mesma transação do chamador.
 */
@Service
public class SuspensaoDeContas {

  private static final Logger LOG = LoggerFactory.getLogger(SuspensaoDeContas.class);

  private final RepositorioDeContas contas;
  private final Sessoes sessoes;
  private final ApplicationEventPublisher eventos;
  private final Clock relogio;

  SuspensaoDeContas(
      RepositorioDeContas contas,
      Sessoes sessoes,
      ApplicationEventPublisher eventos,
      Clock relogio) {
    this.contas = contas;
    this.sessoes = sessoes;
    this.eventos = eventos;
    this.relogio = relogio;
  }

  @Transactional
  public void suspender(ContaId conta, String motivo) {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(motivo, "motivo");
    boolean suspendeu = contas.suspender(conta);
    if (!suspendeu) {
      return;
    }
    sessoes.revogarTodas(conta);
    eventos.publishEvent(new ContaSuspensa(conta, motivo, relogio.instant()));
    LOG.info("Conta {} suspensa imediatamente", conta);
  }
}
