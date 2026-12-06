package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.dominio.MensagemDaConexao;
import bipotheking.net.duora.conexao.dominio.TipoDeMensagemDaConexao;
import bipotheking.net.duora.conta.ContaId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.jspecify.annotations.Nullable;

@Entity
@Immutable
@Table(name = "mensagem_conexao")
class MensagemConexaoEntity {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "conexao_id", nullable = false, updatable = false)
  private UUID conexaoId;

  @Column(name = "seq", nullable = false, insertable = false, updatable = false)
  private long seq;

  @Column(name = "autor", nullable = false, updatable = false)
  private UUID autor;

  @Enumerated(EnumType.STRING)
  @Column(name = "tipo", nullable = false, updatable = false)
  private TipoDeMensagemDaConexao tipo;

  @Column(name = "texto", updatable = false)
  private @Nullable String texto;

  @Column(name = "encontro_id", updatable = false)
  private @Nullable UUID encontroId;

  @Column(name = "criada_em", nullable = false, updatable = false)
  private Instant criadaEm;

  @SuppressWarnings("NullAway.Init")
  protected MensagemConexaoEntity() {}

  MensagemDaConexao paraDominio() {
    return new MensagemDaConexao(
        id,
        conexaoId,
        seq,
        new ContaId(autor),
        tipo,
        Optional.ofNullable(texto),
        Optional.ofNullable(encontroId).map(UUID::toString),
        criadaEm);
  }
}
