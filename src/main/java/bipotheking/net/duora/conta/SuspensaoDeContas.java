package bipotheking.net.duora.conta;

import bipotheking.net.duora.conta.dominio.Conta;
import bipotheking.net.duora.conta.dominio.RepositorioDeContas;
import java.time.Clock;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Suspende uma conta imediatamente, revoga todas as sessões e publica {@link ContaSuspensa} na
 * mesma transação do chamador, respeitando a ordem global de travas.
 */
@Service
public class SuspensaoDeContas {

  private static final Logger LOG = LoggerFactory.getLogger(SuspensaoDeContas.class);

  private final RepositorioDeContas contas;
  private final Sessoes sessoes;
  private final ObjectProvider<AoSuspenderConta> ganchos;
  private final ApplicationEventPublisher eventos;
  private final TransactionTemplate transacao;
  private final Clock relogio;
  private final GuardaAntesDeRevogarSessoes guardaAntesDeRevogar;

  SuspensaoDeContas(
      RepositorioDeContas contas,
      Sessoes sessoes,
      ObjectProvider<AoSuspenderConta> ganchos,
      ApplicationEventPublisher eventos,
      TransactionTemplate transacao,
      Clock relogio,
      GuardaAntesDeRevogarSessoes guardaAntesDeRevogar) {
    this.contas = contas;
    this.sessoes = sessoes;
    this.ganchos = ganchos;
    this.eventos = eventos;
    this.transacao = transacao;
    this.relogio = relogio;
    this.guardaAntesDeRevogar = Objects.requireNonNull(guardaAntesDeRevogar);
  }

  public void suspender(ContaId conta, String motivo) {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(motivo, "motivo");
    transacao.executeWithoutResult(status -> {
      guardaAntesDeRevogar.travar(conta);
      EstadoConta estadoAtual = contas.porId(conta).map(Conta::estado).orElse(null);
      if (estadoAtual != EstadoConta.ATIVA && estadoAtual != EstadoConta.AGUARDANDO_VERIFICACAO) {
        return;
      }
      ganchos.orderedStream().forEach(gancho -> gancho.aoSuspender(conta));
      if (!contas.suspender(conta)) {
        status.setRollbackOnly();
        return;
      }
      sessoes.revogarTodas(conta);
      eventos.publishEvent(new ContaSuspensa(conta, motivo, relogio.instant()));
      LOG.info("Conta {} suspensa imediatamente", conta);
    });
  }
}
