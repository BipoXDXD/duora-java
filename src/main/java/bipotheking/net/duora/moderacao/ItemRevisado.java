package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.texto.SegmentoVisao;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Item capturado do conteúdo produzido pela pessoa denunciada para análise administrativa. */
public record ItemRevisado(
    UUID id,
    String tipo,
    List<SegmentoVisao> segmentos,
    Optional<UUID> imagemId,
    Instant criadoEm) {

  public ItemRevisado {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(tipo, "tipo");
    if (tipo.isBlank()) {
      throw new IllegalArgumentException("tipo em branco");
    }
    Objects.requireNonNull(segmentos, "segmentos");
    segmentos = List.copyOf(segmentos);
    Objects.requireNonNull(imagemId, "imagemId");
    Objects.requireNonNull(criadoEm, "criadoEm");
  }
}
