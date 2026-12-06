package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.BanimentoDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeBanimentos;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Orquestra banimentos formais pela moderação, encerrando denúncias pendentes do alvo. */
@Service
public class Banimentos {

  private final BanimentoDeContas banimentoDeContas;
  private final RepositorioDeBanimentos repositorio;
  private final ApplicationEventPublisher eventos;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  Banimentos(
      BanimentoDeContas banimentoDeContas,
      RepositorioDeBanimentos repositorio,
      ApplicationEventPublisher eventos,
      TransactionTemplate transacao,
      Clock relogio) {
    this.banimentoDeContas = Objects.requireNonNull(banimentoDeContas);
    this.repositorio = Objects.requireNonNull(repositorio);
    this.eventos = Objects.requireNonNull(eventos);
    this.transacao = Objects.requireNonNull(transacao);
    this.relogio = Objects.requireNonNull(relogio);
  }

  public boolean banir(
      ContaId alvo, MotivoBanimento motivo, Optional<UUID> denuncia, ContaId admin) {
    Objects.requireNonNull(alvo, "alvo");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(denuncia, "denuncia");
    Objects.requireNonNull(admin, "admin");
    return Boolean.TRUE.equals(
        transacao.execute(status -> {
          if (!banimentoDeContas.banir(alvo)) {
            return false;
          }
          Instant agora = relogio.instant();
          repositorio.registrar(alvo, motivo, denuncia, admin, agora);
          repositorio.encerrarDenunciasPendentes(alvo, denuncia, admin, agora);
          Optional<MotivoDenuncia> motivoDenuncia = denuncia.flatMap(repositorio::motivoDaDenuncia);
          eventos.publishEvent(
              new BanimentoRegistrado(alvo, motivo, denuncia, motivoDenuncia, agora));
          return true;
        }));
  }
}
