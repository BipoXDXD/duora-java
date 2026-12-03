package bipotheking.net.duora.conexao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "decisao_encontro")
class DecisaoEncontroEntity {

  @EmbeddedId private DecisaoEncontroId id;

  @Column(name = "resposta", nullable = false, updatable = false)
  private String resposta;

  @Column(name = "automatica", nullable = false, updatable = false)
  private boolean automatica;

  @Column(name = "respondida_em", nullable = false, updatable = false)
  private Instant respondidaEm;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected DecisaoEncontroEntity() {}

  DecisaoEncontroId id() {
    return id;
  }

  String resposta() {
    return resposta;
  }

  boolean automatica() {
    return automatica;
  }

  Instant respondidaEm() {
    return respondidaEm;
  }
}
