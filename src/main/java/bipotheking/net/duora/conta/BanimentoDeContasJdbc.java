package bipotheking.net.duora.conta;

import bipotheking.net.duora.conta.dominio.Conta;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.RepositorioDeBloqueios;
import bipotheking.net.duora.conta.dominio.RepositorioDeContas;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Bane contas imediatamente, revoga sessões, bloqueia o e-mail por HMAC e publica {@link
 * ContaBanida} na mesma transação, respeitando a ordem global de travas ({@code A -> S -> voz ->
 * streams}).
 */
@Service
class BanimentoDeContasJdbc implements BanimentoDeContas {

  private static final Logger LOG = LoggerFactory.getLogger(BanimentoDeContasJdbc.class);
  private static final String MOTIVO_BLOQUEIO = "BANIMENTO";

  private final RepositorioDeContas contas;
  private final RepositorioDeBloqueios bloqueios;
  private final ResumoDeEmail resumoDeEmail;
  private final Sessoes sessoes;
  private final ObjectProvider<AoBanirConta> ganchos;
  private final ApplicationEventPublisher eventos;
  private final TransactionTemplate transacao;
  private final Clock relogio;
  private final GuardaAntesDeRevogarSessoes guardaAntesDeRevogar;

  BanimentoDeContasJdbc(
      RepositorioDeContas contas,
      RepositorioDeBloqueios bloqueios,
      ResumoDeEmail resumoDeEmail,
      Sessoes sessoes,
      ObjectProvider<AoBanirConta> ganchos,
      ApplicationEventPublisher eventos,
      TransactionTemplate transacao,
      Clock relogio,
      GuardaAntesDeRevogarSessoes guardaAntesDeRevogar) {
    this.contas = Objects.requireNonNull(contas);
    this.bloqueios = Objects.requireNonNull(bloqueios);
    this.resumoDeEmail = Objects.requireNonNull(resumoDeEmail);
    this.sessoes = Objects.requireNonNull(sessoes);
    this.ganchos = Objects.requireNonNull(ganchos);
    this.eventos = Objects.requireNonNull(eventos);
    this.transacao = Objects.requireNonNull(transacao);
    this.relogio = Objects.requireNonNull(relogio);
    this.guardaAntesDeRevogar = Objects.requireNonNull(guardaAntesDeRevogar);
  }

  @Override
  public boolean banir(ContaId conta) {
    Objects.requireNonNull(conta, "conta");
    return Boolean.TRUE.equals(
        transacao.execute(status -> {
          guardaAntesDeRevogar.travar(conta);
          Optional<Conta> atualOpt = contas.porId(conta);
          if (atualOpt.isEmpty()) {
            return false;
          }
          Conta atual = atualOpt.get();
          EstadoConta estadoAtual = atual.estado();
          if (estadoAtual != EstadoConta.AGUARDANDO_VERIFICACAO
              && estadoAtual != EstadoConta.ATIVA
              && estadoAtual != EstadoConta.SUSPENSA) {
            return false;
          }
          ganchos.orderedStream().forEach(gancho -> gancho.aoBanir(conta));
          if (!contas.banir(conta)) {
            status.setRollbackOnly();
            return false;
          }
          sessoes.revogarTodas(conta);
          Instant agora = relogio.instant();
          Email email = Objects.requireNonNull(atual.email(), "Conta elegível sem e-mail");
          bloqueios.bloquear(resumoDeEmail.de(email), MOTIVO_BLOQUEIO, agora);
          eventos.publishEvent(new ContaBanida(conta, agora));
          LOG.info("Conta {} banida imediatamente", conta);
          return true;
        }));
  }

  @Override
  public boolean reativar(ContaId conta) {
    Objects.requireNonNull(conta, "conta");
    return Boolean.TRUE.equals(
        transacao.execute(status -> {
          Optional<Conta> atual = contas.travar(conta);
          if (atual.isEmpty() || atual.get().estado() != EstadoConta.SUSPENSA) {
            return false;
          }
          return contas.reativar(conta);
        }));
  }

  @Override
  public boolean revogarBanimento(ContaId conta) {
    Objects.requireNonNull(conta, "conta");
    return Boolean.TRUE.equals(
        transacao.execute(status -> {
          Optional<Conta> atual = contas.travar(conta);
          if (atual.isEmpty() || atual.get().estado() != EstadoConta.BANIDA) {
            return false;
          }
          if (!contas.revogarBanimento(conta)) {
            return false;
          }
          Email email = Objects.requireNonNull(atual.get().email(), "Conta banida sem e-mail");
          bloqueios.desbloquearPorMotivo(resumoDeEmail.de(email), MOTIVO_BLOQUEIO);
          return true;
        }));
  }
}
