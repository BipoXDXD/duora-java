package bipotheking.net.duora.moderacao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Snapshot binário restrito: sem associações ORM nem URL pública. */
@Entity
@Immutable
@Table(name = "clipe_de_voz")
class ClipeDeVozEntity {

  @Id
  @Column(name = "denuncia_id", nullable = false, updatable = false)
  private UUID denunciaId;

  @Column(name = "conteudo", nullable = false, updatable = false)
  private byte[] conteudo;

  @Column(name = "duracao_ms", nullable = false, updatable = false)
  private int duracaoMs;

  @Column(name = "bytes", nullable = false, updatable = false)
  private int bytes;

  @Column(name = "recebido_em", nullable = false, updatable = false)
  private Instant recebidoEm;

  @Column(name = "consentimento_em", nullable = false, updatable = false)
  private Instant consentimentoEm;

  @SuppressWarnings("NullAway.Init")
  protected ClipeDeVozEntity() {}
}
