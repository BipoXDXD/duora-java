package bipotheking.net.duora.moderacao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
class BloqueioId implements Serializable {

  @Serial private static final long serialVersionUID = 1L;

  @Column(name = "quem", nullable = false, updatable = false)
  private UUID quem;

  @Column(name = "alvo", nullable = false, updatable = false)
  private UUID alvo;

  @SuppressWarnings("NullAway.Init")
  protected BloqueioId() {}

  BloqueioId(UUID quem, UUID alvo) {
    this.quem = Objects.requireNonNull(quem);
    this.alvo = Objects.requireNonNull(alvo);
  }

  UUID quem() {
    return quem;
  }

  UUID alvo() {
    return alvo;
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof BloqueioId outro)) {
      return false;
    }
    return Objects.equals(quem, outro.quem) && Objects.equals(alvo, outro.alvo);
  }

  @Override
  public int hashCode() {
    return Objects.hash(quem, alvo);
  }
}
