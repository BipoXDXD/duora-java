package bipotheking.net.duora.moderacao;

import java.util.Objects;

/** Contexto informado pelo cliente; a identidade do denunciado nunca vem no JSON. */
public record ContextoDenuncia(TipoDeContextoDenuncia tipo, String referencia) {

  public ContextoDenuncia {
    Objects.requireNonNull(tipo, "tipo");
    Objects.requireNonNull(referencia, "referencia");
    if (referencia.isBlank()) {
      throw new IllegalArgumentException("referencia em branco");
    }
  }
}
