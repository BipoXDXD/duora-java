package bipotheking.net.duora.voz;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Identificador do contexto dono da chamada. {@code CONEXAO} exige UUID completo em forma canônica;
 * {@code ENCONTRO} permanece opaco para comparação pelo dono.
 */
public record ContextoDeVoz(TipoDeContexto tipo, String id) {

  private static final Pattern UUID_COMPLETO =
      Pattern.compile(
          "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

  public ContextoDeVoz {
    Objects.requireNonNull(tipo, "tipo");
    Objects.requireNonNull(id, "id");
    if (id.isBlank()) {
      throw new IllegalArgumentException("id do contexto não pode ser vazio");
    }
    if (tipo == TipoDeContexto.CONEXAO) {
      if (!UUID_COMPLETO.matcher(id).matches()) {
        throw new IllegalArgumentException("contexto CONEXAO exige UUID completo");
      }
      id = UUID.fromString(id).toString();
    }
  }
}
