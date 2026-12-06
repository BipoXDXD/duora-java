package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.OrigemCasoAbuso;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Metadados e impressões criptográficas para reporte manual à Polícia Federal / SaferNet. */
public record PacoteDeReporte(
    UUID id,
    UUID imagemId,
    OrigemCasoAbuso origem,
    @Nullable UUID contaSuspeita,
    @Nullable String contaSuspeitaApelido,
    @Nullable UUID denunciaId,
    Instant criadoEm,
    @Nullable String sha256Nitida,
    @Nullable String sha256Borrada,
    @Nullable Long tamanhoNitidaBytes,
    boolean materialDisponivel,
    List<String> canaisOficiais) {

  public PacoteDeReporte {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(imagemId, "imagemId");
    Objects.requireNonNull(origem, "origem");
    Objects.requireNonNull(criadoEm, "criadoEm");
    Objects.requireNonNull(canaisOficiais, "canaisOficiais");
    canaisOficiais = List.copyOf(canaisOficiais);
  }

  @Override
  public String toString() {
    return "PacoteDeReporte[id=" + id + ", imagemId=" + imagemId + ", origem=" + origem + "]";
  }
}
