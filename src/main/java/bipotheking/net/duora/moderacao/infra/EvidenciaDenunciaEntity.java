package bipotheking.net.duora.moderacao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "evidencia_denuncia")
class EvidenciaDenunciaEntity {

  @Id
  @Column(name = "denuncia_id", nullable = false, updatable = false)
  private UUID denunciaId;

  @Column(name = "disponivel", nullable = false)
  private boolean disponivel;

  @Column(name = "contexto", nullable = false, updatable = false)
  private String contexto;

  @Column(name = "cenario", updatable = false)
  private @Nullable String cenario;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "itens", columnDefinition = "jsonb", nullable = false)
  private String itens;

  @Column(name = "capturada_em", nullable = false, updatable = false)
  private Instant capturadaEm;

  @SuppressWarnings("NullAway.Init")
  protected EvidenciaDenunciaEntity() {}

  EvidenciaDenunciaEntity(
      UUID denunciaId,
      boolean disponivel,
      String contexto,
      @Nullable String cenario,
      String itens,
      Instant capturadaEm) {
    this.denunciaId = Objects.requireNonNull(denunciaId);
    this.disponivel = disponivel;
    this.contexto = Objects.requireNonNull(contexto);
    this.cenario = cenario;
    this.itens = Objects.requireNonNull(itens);
    this.capturadaEm = Objects.requireNonNull(capturadaEm);
  }

  UUID denunciaId() {
    return denunciaId;
  }

  boolean disponivel() {
    return disponivel;
  }

  String contexto() {
    return contexto;
  }

  @Nullable String cenario() {
    return cenario;
  }

  String itens() {
    return itens;
  }

  void atualizarDisponibilidade(boolean disponivel, String itens) {
    this.disponivel = disponivel;
    this.itens = Objects.requireNonNull(itens);
  }
}
