package bipotheking.net.duora.moderacao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "bloqueio")
class BloqueioEntity {

  @EmbeddedId private BloqueioId id;

  @Column(name = "criado_em", nullable = false, updatable = false)
  private Instant criadoEm;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected BloqueioEntity() {}

  BloqueioEntity(BloqueioId id, Instant criadoEm) {
    this.id = Objects.requireNonNull(id);
    this.criadoEm = Objects.requireNonNull(criadoEm);
  }

  BloqueioId id() {
    return id;
  }

  Instant criadoEm() {
    return criadoEm;
  }
}
