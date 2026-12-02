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
@Table(name = "janela_decisao")
class JanelaDecisaoEntity {

  @Id
  @Column(name = "encontro_id", nullable = false, updatable = false)
  private UUID encontroId;

  @Column(name = "aberta_em", nullable = false, updatable = false)
  private Instant abertaEm;

  @Column(name = "prazo", nullable = false, updatable = false)
  private Instant prazo;

  @Column(name = "concluida", nullable = false)
  private boolean concluida;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected JanelaDecisaoEntity() {}

  UUID encontroId() {
    return encontroId;
  }

  Instant abertaEm() {
    return abertaEm;
  }

  Instant prazo() {
    return prazo;
  }

  boolean concluida() {
    return concluida;
  }
}
