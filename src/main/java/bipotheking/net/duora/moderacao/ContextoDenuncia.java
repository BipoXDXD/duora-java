package bipotheking.net.duora.moderacao;

import java.util.Objects;
import java.util.UUID;

/** Contexto informado pelo cliente; a identidade do denunciado nunca vem no JSON. */
public record ContextoDenuncia(TipoDeContextoDenuncia tipo, String referencia) {

  public ContextoDenuncia {
    Objects.requireNonNull(tipo, "tipo");
    Objects.requireNonNull(referencia, "referencia");
    if (referencia.isBlank()) {
      throw new IllegalArgumentException("referencia em branco");
    }
    if (tipo == TipoDeContextoDenuncia.CONEXAO || tipo == TipoDeContextoDenuncia.MENSAGEM_CONEXAO) {
      try {
        referencia = UUID.fromString(referencia).toString();
      } catch (IllegalArgumentException _) {
        throw CodigoModeracao.CONTEXTO_INEXISTENTE.erro();
      }
    }
  }
}
