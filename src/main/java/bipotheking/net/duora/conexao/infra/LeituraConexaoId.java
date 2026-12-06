package bipotheking.net.duora.conexao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
class LeituraConexaoId implements Serializable {

  @Serial private static final long serialVersionUID = 1L;

  @Column(name = "conexao_id", nullable = false, updatable = false)
  private UUID conexaoId;

  @Column(name = "conta_id", nullable = false, updatable = false)
  private UUID contaId;

  @SuppressWarnings("NullAway.Init")
  protected LeituraConexaoId() {}

  LeituraConexaoId(UUID conexaoId, UUID contaId) {
    this.conexaoId = Objects.requireNonNull(conexaoId);
    this.contaId = Objects.requireNonNull(contaId);
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof LeituraConexaoId outro)) {
      return false;
    }
    return Objects.equals(conexaoId, outro.conexaoId) && Objects.equals(contaId, outro.contaId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(conexaoId, contaId);
  }
}
