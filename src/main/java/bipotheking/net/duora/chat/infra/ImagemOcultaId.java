package bipotheking.net.duora.chat.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
class ImagemOcultaId implements Serializable {

  private static final long serialVersionUID = 1L;

  @Column(name = "imagem_id", nullable = false, updatable = false)
  private UUID imagemId;

  @Column(name = "conta_id", nullable = false, updatable = false)
  private UUID contaId;

  @SuppressWarnings("NullAway.Init")
  protected ImagemOcultaId() {}

  ImagemOcultaId(UUID imagemId, UUID contaId) {
    this.imagemId = Objects.requireNonNull(imagemId);
    this.contaId = Objects.requireNonNull(contaId);
  }

  UUID imagemId() {
    return imagemId;
  }

  UUID contaId() {
    return contaId;
  }

  @Override
  public boolean equals(Object outro) {
    if (this == outro) {
      return true;
    }
    if (!(outro instanceof ImagemOcultaId outroId)) {
      return false;
    }
    return Objects.equals(imagemId, outroId.imagemId) && Objects.equals(contaId, outroId.contaId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(imagemId, contaId);
  }
}
