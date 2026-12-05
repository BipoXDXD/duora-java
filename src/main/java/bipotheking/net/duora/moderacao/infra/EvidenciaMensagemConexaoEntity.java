package bipotheking.net.duora.moderacao.infra;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.jspecify.annotations.Nullable;

/** Snapshot escalar: nenhuma associação ORM com mensagem, conexão, autor ou denúncia. */
@Entity
@Immutable
@Table(name = "evidencia_mensagem_conexao")
class EvidenciaMensagemConexaoEntity {

  @Id
  @Column(name = "denuncia_id", nullable = false, updatable = false)
  private UUID denunciaId;

  @Column(name = "conexao_id", nullable = false, updatable = false)
  private UUID conexaoId;

  @Column(name = "mensagem_id", nullable = false, updatable = false)
  private UUID mensagemId;

  @Column(name = "seq", nullable = false, updatable = false)
  private long seq;

  @Column(name = "tipo", nullable = false, updatable = false)
  private String tipo;

  @Column(name = "texto", updatable = false)
  private @Nullable String texto;

  @Column(name = "encontro_id", updatable = false)
  private @Nullable UUID encontroId;

  @Column(name = "criada_em", nullable = false, updatable = false)
  private Instant criadaEm;

  @SuppressWarnings("NullAway.Init")
  protected EvidenciaMensagemConexaoEntity() {}
}
