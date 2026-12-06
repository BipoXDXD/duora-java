package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.OrigemCasoAbuso;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Visão detalhada de caso manual de abuso infantil para triagem e reporte oficial. */
public record CasoDeAbusoDetalhe(
    UUID id,
    UUID imagemId,
    OrigemCasoAbuso origem,
    @Nullable UUID contaSuspeita,
    @Nullable String contaSuspeitaApelido,
    @Nullable UUID denunciaId,
    @Nullable String protocolo,
    Instant criadoEm,
    @Nullable Instant reportadoEm,
    @Nullable Instant materialApagadoEm,
    boolean materialDisponivel) {

  public CasoDeAbusoDetalhe {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(imagemId, "imagemId");
    Objects.requireNonNull(origem, "origem");
    Objects.requireNonNull(criadoEm, "criadoEm");
  }
}
