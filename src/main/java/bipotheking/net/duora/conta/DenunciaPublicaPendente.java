package bipotheking.net.duora.conta;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Denúncia enviada pelo canal público (/denunciar) ainda aguardando triagem. */
public record DenunciaPublicaPendente(
    UUID id,
    String motivo,
    String descricao,
    @Nullable String referencia,
    @Nullable String emailContato,
    Instant criadaEm) {

  public DenunciaPublicaPendente {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(descricao, "descricao");
    Objects.requireNonNull(criadaEm, "criadaEm");
  }
}
