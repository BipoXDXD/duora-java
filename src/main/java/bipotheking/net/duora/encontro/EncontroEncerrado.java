package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.pareamento.ParDeContas;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Evento publicado na transação de encerramento de um encontro com par. */
public record EncontroEncerrado(
    String encontroId,
    ParDeContas par,
    Motivo motivo,
    Optional<ContaId> quem,
    Instant em,
    String cenarioId) {

  /** Motivo público do encerramento exposto fora do módulo de encontro. */
  public enum Motivo {
    TEMPO_ESGOTADO,
    ACORDO,
    SAIU,
    DENUNCIA,
    BLOQUEIO,
    SUSPENSAO,
    BANIMENTO,
    CONVITE_EXPIROU,
    CANCELADO
  }

  public EncontroEncerrado {
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(par, "par");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(quem, "quem");
    Objects.requireNonNull(em, "em");
    Objects.requireNonNull(cenarioId, "cenarioId");
  }
}
