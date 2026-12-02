package bipotheking.net.duora.chat;

import java.util.Objects;
import java.util.UUID;

/** Metadados públicos de uma imagem enviada no chat do encontro (Task 6). */
public record ImagemVisao(UUID id, String urlBorrada, String urlNitida, int largura, int altura) {

  public ImagemVisao {
    Objects.requireNonNull(id);
    Objects.requireNonNull(urlBorrada);
    Objects.requireNonNull(urlNitida);
  }
}
