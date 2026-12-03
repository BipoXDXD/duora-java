package bipotheking.net.duora.conexao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "conexao")
class ConexaoEntity {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "conta_menor", nullable = false, updatable = false)
  private UUID contaMenor;

  @Column(name = "conta_maior", nullable = false, updatable = false)
  private UUID contaMaior;

  @Column(name = "encontro_id", updatable = false)
  private @Nullable UUID encontroId;

  @Column(name = "criada_em", nullable = false, updatable = false)
  private Instant criadaEm;

  @Column(name = "desfeita_em")
  private @Nullable Instant desfeitaEm;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected ConexaoEntity() {}

  UUID id() {
    return id;
  }

  UUID contaMenor() {
    return contaMenor;
  }

  UUID contaMaior() {
    return contaMaior;
  }

  Instant criadaEm() {
    return criadaEm;
  }
}
