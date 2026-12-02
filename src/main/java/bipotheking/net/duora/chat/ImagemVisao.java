package bipotheking.net.duora.chat;

import bipotheking.net.duora.chat.dominio.ImagemDoEncontro;
import java.util.Objects;
import java.util.UUID;

/** Metadados públicos de uma imagem enviada no chat do encontro (Task 6). */
public record ImagemVisao(UUID id, String urlBorrada, String urlNitida, int largura, int altura) {

  public ImagemVisao {
    Objects.requireNonNull(id);
    Objects.requireNonNull(urlBorrada);
    Objects.requireNonNull(urlNitida);
  }

  public static ImagemVisao de(ImagemDoEncontro imagem) {
    Objects.requireNonNull(imagem);
    String base = "/api/encontro/imagens/" + imagem.id();
    return new ImagemVisao(
        imagem.id(), base + "/borrada", base + "/nitida", imagem.largura(), imagem.altura());
  }
}
