package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.dominio.MotivoEncerramento;
import bipotheking.net.duora.pareamento.ParDeContas;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Evento publicado na transação de encerramento de um encontro com par. */
public record EncontroEncerrado(
    String encontroId,
    ParDeContas par,
    MotivoEncerramento motivo,
    Optional<ContaId> quem,
    Instant em) {

  public EncontroEncerrado {
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(par, "par");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(quem, "quem");
    Objects.requireNonNull(em, "em");
  }
}
