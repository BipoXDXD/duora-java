package bipotheking.net.duora.conexao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "preferencia_conversa")
class PreferenciaDeConversaEntity {

  @EmbeddedId private Chave id;

  @Column(name = "oculta_em")
  private @Nullable Instant ocultaEm;

  @Column(name = "avisos", nullable = false)
  private boolean avisos;

  @Column(name = "lembrete_em")
  private @Nullable Instant lembreteEm;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected PreferenciaDeConversaEntity() {}

  @Embeddable
  static class Chave implements Serializable {

    @Serial private static final long serialVersionUID = 1L;

    @Column(name = "conexao_id", nullable = false, updatable = false)
    private UUID conexaoId;

    @Column(name = "conta_id", nullable = false, updatable = false)
    private UUID contaId;

    @SuppressWarnings("NullAway.Init")
    protected Chave() {}

    @Override
    public boolean equals(Object objeto) {
      if (this == objeto) {
        return true;
      }
      return objeto instanceof Chave outra
          && Objects.equals(conexaoId, outra.conexaoId)
          && Objects.equals(contaId, outra.contaId);
    }

    @Override
    public int hashCode() {
      return Objects.hash(conexaoId, contaId);
    }
  }
}
