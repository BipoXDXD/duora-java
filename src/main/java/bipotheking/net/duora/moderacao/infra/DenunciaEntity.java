package bipotheking.net.duora.moderacao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "denuncia")
class DenunciaEntity {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "origem", nullable = false, updatable = false)
  private String origem;

  @Column(name = "denunciante", updatable = false)
  private @Nullable UUID denunciante;

  @Column(name = "denunciado", nullable = false, updatable = false)
  private UUID denunciado;

  @Column(name = "motivo", nullable = false, updatable = false)
  private String motivo;

  @Column(name = "detalhe", updatable = false)
  private @Nullable String detalhe;

  @Column(name = "contexto_tipo", nullable = false, updatable = false)
  private String contextoTipo;

  @Column(name = "contexto_ref", nullable = false, updatable = false)
  private String contextoRef;

  @Column(name = "situacao", nullable = false)
  private String situacao;

  @Column(name = "criada_em", nullable = false, updatable = false)
  private Instant criadaEm;

  @Column(name = "resolvida_em")
  private @Nullable Instant resolvidaEm;

  @Column(name = "resolvida_por")
  private @Nullable UUID resolvidaPor;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected DenunciaEntity() {}

  DenunciaEntity(
      UUID id,
      String origem,
      @Nullable UUID denunciante,
      UUID denunciado,
      String motivo,
      @Nullable String detalhe,
      String contextoTipo,
      String contextoRef,
      String situacao,
      Instant criadaEm) {
    this.id = Objects.requireNonNull(id);
    this.origem = Objects.requireNonNull(origem);
    this.denunciante = denunciante;
    this.denunciado = Objects.requireNonNull(denunciado);
    this.motivo = Objects.requireNonNull(motivo);
    this.detalhe = detalhe;
    this.contextoTipo = Objects.requireNonNull(contextoTipo);
    this.contextoRef = Objects.requireNonNull(contextoRef);
    this.situacao = Objects.requireNonNull(situacao);
    this.criadaEm = Objects.requireNonNull(criadaEm);
  }

  UUID id() {
    return id;
  }
}
