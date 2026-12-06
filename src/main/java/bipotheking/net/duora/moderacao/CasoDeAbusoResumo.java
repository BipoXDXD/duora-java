package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.OrigemCasoAbuso;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Resumo de caso aberto de abuso infantil na fila administrativa. */
public record CasoDeAbusoResumo(
    UUID id,
    UUID imagemId,
    OrigemCasoAbuso origem,
    @Nullable UUID contaSuspeita,
    @Nullable UUID denunciaId,
    Instant criadoEm,
    @Nullable Instant reportadoEm,
    @Nullable Instant materialApagadoEm) {

  public CasoDeAbusoResumo {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(imagemId, "imagemId");
    Objects.requireNonNull(origem, "origem");
    Objects.requireNonNull(criadoEm, "criadoEm");
  }
}
