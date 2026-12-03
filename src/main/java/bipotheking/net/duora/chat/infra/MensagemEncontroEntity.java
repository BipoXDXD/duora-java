package bipotheking.net.duora.chat.infra;

import bipotheking.net.duora.chat.dominio.MensagemDoEncontro;
import bipotheking.net.duora.chat.dominio.TipoDeMensagem;
import bipotheking.net.duora.conta.ContaId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "mensagem_encontro")
class MensagemEncontroEntity {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Generated(event = EventType.INSERT)
  @Column(name = "seq", nullable = false, insertable = false, updatable = false)
  private @Nullable Long seq;

  @Column(name = "encontro_id", nullable = false, updatable = false)
  private UUID encontroId;

  @Column(name = "autor", nullable = false, updatable = false)
  private UUID autor;

  @Column(name = "tipo", nullable = false, updatable = false)
  private String tipo;

  @Column(name = "texto")
  private @Nullable String texto;

  @Column(name = "imagem_id")
  private @Nullable UUID imagemId;

  @Column(name = "sinalizada", nullable = false)
  private boolean sinalizada;

  @Column(name = "criada_em", nullable = false, updatable = false)
  private Instant criadaEm;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected MensagemEncontroEntity() {}

  private MensagemEncontroEntity(
      UUID id,
      UUID encontroId,
      UUID autor,
      String tipo,
      @Nullable String texto,
      @Nullable UUID imagemId,
      boolean sinalizada,
      Instant criadaEm) {
    this.id = Objects.requireNonNull(id);
    this.encontroId = Objects.requireNonNull(encontroId);
    this.autor = Objects.requireNonNull(autor);
    this.tipo = Objects.requireNonNull(tipo);
    this.texto = texto;
    this.imagemId = imagemId;
    this.sinalizada = sinalizada;
    this.criadaEm = Objects.requireNonNull(criadaEm);
  }

  static MensagemEncontroEntity texto(
      UUID id, UUID encontroId, ContaId autor, String texto, Instant criadaEm) {
    return new MensagemEncontroEntity(
        id,
        encontroId,
        autor.valor(),
        TipoDeMensagem.TEXTO.name(),
        Objects.requireNonNull(texto),
        null,
        false,
        criadaEm);
  }

  static MensagemEncontroEntity imagem(
      UUID id, UUID encontroId, ContaId autor, UUID imagemId, Instant criadaEm) {
    return new MensagemEncontroEntity(
        id,
        encontroId,
        autor.valor(),
        TipoDeMensagem.IMAGEM.name(),
        null,
        Objects.requireNonNull(imagemId),
        false,
        criadaEm);
  }

  MensagemDoEncontro paraDominio() {
    long seqGerado = Objects.requireNonNull(seq, "seq ainda não gerado pelo PostgreSQL");
    return new MensagemDoEncontro(
        id,
        seqGerado,
        encontroId,
        new ContaId(autor),
        TipoDeMensagem.valueOf(tipo),
        texto,
        imagemId,
        sinalizada,
        criadaEm);
  }
}
