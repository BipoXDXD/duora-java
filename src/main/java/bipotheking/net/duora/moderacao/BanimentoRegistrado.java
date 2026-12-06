package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Evento publicado na transação quando um banimento formal é registrado na moderação. */
public record BanimentoRegistrado(
    ContaId conta,
    MotivoBanimento motivo,
    Optional<UUID> denunciaId,
    Optional<MotivoDenuncia> motivoDenuncia,
    Instant em) {

  public BanimentoRegistrado {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(denunciaId, "denunciaId");
    Objects.requireNonNull(motivoDenuncia, "motivoDenuncia");
    Objects.requireNonNull(em, "em");
  }
}
