package bipotheking.net.duora.chat.infra;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.Objects;

@Entity
@Table(name = "imagem_oculta")
class ImagemOcultaEntity {

  @EmbeddedId private ImagemOcultaId id;

  @SuppressWarnings("NullAway.Init")
  protected ImagemOcultaEntity() {}

  ImagemOcultaEntity(ImagemOcultaId id) {
    this.id = Objects.requireNonNull(id);
  }

  ImagemOcultaId id() {
    return id;
  }
}
