package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import java.util.Optional;

/** Comando de domínio validado para registrar uma denúncia feita por uma conta autenticada. */
public record NovaDenuncia(
    ContaId denunciante,
    ContaId denunciado,
    MotivoDenuncia motivo,
    Optional<String> detalhe,
    ContextoDenuncia contexto) {

  public NovaDenuncia {
    Objects.requireNonNull(denunciante, "denunciante");
    Objects.requireNonNull(denunciado, "denunciado");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(detalhe, "detalhe");
    Objects.requireNonNull(contexto, "contexto");
    if (denunciante.equals(denunciado)) {
      throw new IllegalArgumentException("Denunciante e denunciado não podem ser a mesma conta");
    }
  }
}
