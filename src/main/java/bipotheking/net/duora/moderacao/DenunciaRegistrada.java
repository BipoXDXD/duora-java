package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import java.util.UUID;

/** Publicado na mesma transação em que uma denúncia é registrada. */
public record DenunciaRegistrada(
    UUID id,
    ContaId denunciante,
    ContaId denunciado,
    MotivoDenuncia motivo,
    ContextoDenuncia contexto) {

  public DenunciaRegistrada {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(denunciante, "denunciante");
    Objects.requireNonNull(denunciado, "denunciado");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(contexto, "contexto");
  }
}
