package bipotheking.net.duora.moderacao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "banimento")
class BanimentoEntity {

  @Id
  @Column(name = "conta_id", nullable = false, updatable = false)
  private UUID contaId;

  @Column(name = "motivo", nullable = false)
  private String motivo;

  @Column(name = "denuncia_id")
  private @Nullable UUID denunciaId;

  @Column(name = "admin", nullable = false)
  private UUID admin;

  @Column(name = "banida_em", nullable = false)
  private Instant banidaEm;

  @Column(name = "revertido_em")
  private @Nullable Instant revertidoEm;

  @SuppressWarnings("NullAway.Init")
  protected BanimentoEntity() {}

  BanimentoEntity(
      UUID contaId,
      String motivo,
      @Nullable UUID denunciaId,
      UUID admin,
      Instant banidaEm,
      @Nullable Instant revertidoEm) {
    this.contaId = Objects.requireNonNull(contaId);
    this.motivo = Objects.requireNonNull(motivo);
    this.denunciaId = denunciaId;
    this.admin = Objects.requireNonNull(admin);
    this.banidaEm = Objects.requireNonNull(banidaEm);
    this.revertidoEm = revertidoEm;
  }

  UUID contaId() {
    return contaId;
  }

  void atualizar(String motivo, @Nullable UUID denunciaId, UUID admin, Instant banidaEm) {
    this.motivo = Objects.requireNonNull(motivo);
    this.denunciaId = denunciaId;
    this.admin = Objects.requireNonNull(admin);
    this.banidaEm = Objects.requireNonNull(banidaEm);
    this.revertidoEm = null;
  }
}
