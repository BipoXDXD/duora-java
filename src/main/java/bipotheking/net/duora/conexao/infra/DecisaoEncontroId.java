package bipotheking.net.duora.conexao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
class DecisaoEncontroId implements Serializable {

  @Serial private static final long serialVersionUID = 1L;

  @Column(name = "encontro_id", nullable = false, updatable = false)
  private UUID encontroId;

  @Column(name = "conta_id", nullable = false, updatable = false)
  private UUID contaId;

  @SuppressWarnings("NullAway.Init")
  protected DecisaoEncontroId() {}

  DecisaoEncontroId(UUID encontroId, UUID contaId) {
    this.encontroId = Objects.requireNonNull(encontroId);
    this.contaId = Objects.requireNonNull(contaId);
  }

  UUID encontroId() {
    return encontroId;
  }

  UUID contaId() {
    return contaId;
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof DecisaoEncontroId outro)) {
      return false;
    }
    return Objects.equals(encontroId, outro.encontroId) && Objects.equals(contaId, outro.contaId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(encontroId, contaId);
  }
}
