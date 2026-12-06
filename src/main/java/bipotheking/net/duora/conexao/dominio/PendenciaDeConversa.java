package bipotheking.net.duora.conexao.dominio;

import java.util.Objects;
import java.util.UUID;

/** Identidade da necessidade de resposta; seguimentos do outro conservam a mesma identidade. */
public record PendenciaDeConversa(UUID conexaoId, String id) {
  public PendenciaDeConversa {
    Objects.requireNonNull(conexaoId);
    Objects.requireNonNull(id);
  }
}
