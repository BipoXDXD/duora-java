package bipotheking.net.duora.chat.infra;

import bipotheking.net.duora.chat.dominio.ImagemDoEncontro;
import bipotheking.net.duora.conta.ContaId;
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
@Table(name = "imagem_encontro")
class ImagemEncontroEntity {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "encontro_id", nullable = false, updatable = false)
  private UUID encontroId;

  @Column(name = "autor", nullable = false, updatable = false)
  private UUID autor;

  @Column(name = "largura", nullable = false, updatable = false)
  private int largura;

  @Column(name = "altura", nullable = false, updatable = false)
  private int altura;

  @Column(name = "criada_em", nullable = false, updatable = false)
  private Instant criadaEm;

  @Version
  @Column(name = "versao", nullable = false)
  private @Nullable Long versao;

  @SuppressWarnings("NullAway.Init")
  protected ImagemEncontroEntity() {}

  private ImagemEncontroEntity(
      UUID id, UUID encontroId, UUID autor, int largura, int altura, Instant criadaEm) {
    this.id = Objects.requireNonNull(id);
    this.encontroId = Objects.requireNonNull(encontroId);
    this.autor = Objects.requireNonNull(autor);
    this.largura = largura;
    this.altura = altura;
    this.criadaEm = Objects.requireNonNull(criadaEm);
  }

  static ImagemEncontroEntity de(ImagemDoEncontro imagem) {
    return new ImagemEncontroEntity(
        imagem.id(),
        imagem.encontroId(),
        imagem.autor().valor(),
        imagem.largura(),
        imagem.altura(),
        imagem.criadaEm());
  }

  ImagemDoEncontro paraDominio() {
    return new ImagemDoEncontro(id, encontroId, new ContaId(autor), largura, altura, criadaEm);
  }
}
