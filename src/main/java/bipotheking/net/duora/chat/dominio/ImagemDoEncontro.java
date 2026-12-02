package bipotheking.net.duora.chat.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Imagem persistida no chat de um encontro. */
public record ImagemDoEncontro(
    UUID id, UUID encontroId, ContaId autor, int largura, int altura, Instant criadaEm) {

  public ImagemDoEncontro {
    Objects.requireNonNull(id);
    Objects.requireNonNull(encontroId);
    Objects.requireNonNull(autor);
    if (largura <= 0 || altura <= 0) {
      throw new IllegalArgumentException("Dimensões da imagem devem ser positivas");
    }
    Objects.requireNonNull(criadaEm);
  }
}
