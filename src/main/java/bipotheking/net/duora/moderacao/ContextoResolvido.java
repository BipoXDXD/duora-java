package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import java.util.Optional;

/** Resultado da resolução do contexto no servidor. */
public record ContextoResolvido(ContaId outro, Optional<String> encontroId) {

  public ContextoResolvido {
    Objects.requireNonNull(outro, "outro");
    Objects.requireNonNull(encontroId, "encontroId");
  }
}
