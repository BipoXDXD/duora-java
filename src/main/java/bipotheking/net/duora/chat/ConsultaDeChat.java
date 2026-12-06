package bipotheking.net.duora.chat;

import bipotheking.net.duora.chat.dominio.MensagemDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeImagensDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeMensagensDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Porta pública somente-leitura para outros módulos resolverem referências de mensagens e imagens.
 */
@Component
public class ConsultaDeChat {

  public record MensagemResumo(UUID id, UUID encontroId, ContaId autor) {}

  public record ImagemResumo(UUID id, UUID encontroId, ContaId autor) {}

  public record MensagemParaModeracao(
      UUID id,
      UUID encontroId,
      ContaId autor,
      String tipo,
      @Nullable String texto,
      @Nullable UUID imagemId,
      Instant criadaEm) {
    private static MensagemParaModeracao de(MensagemDoEncontro m) {
      return new MensagemParaModeracao(
          m.id(),
          m.encontroId(),
          m.autor(),
          m.tipo().name(),
          m.texto(),
          m.imagemId(),
          m.criadaEm());
    }
  }

  public record ImagemParaModeracao(UUID id, UUID encontroId, ContaId autor, Instant criadaEm) {}

  private final RepositorioDeMensagensDoEncontro mensagens;
  private final RepositorioDeImagensDoEncontro imagens;

  ConsultaDeChat(
      RepositorioDeMensagensDoEncontro mensagens, RepositorioDeImagensDoEncontro imagens) {
    this.mensagens = Objects.requireNonNull(mensagens);
    this.imagens = Objects.requireNonNull(imagens);
  }

  public Optional<MensagemResumo> mensagem(UUID id) {
    return mensagens
        .porId(Objects.requireNonNull(id))
        .map(m -> new MensagemResumo(m.id(), m.encontroId(), m.autor()));
  }

  public Optional<ImagemResumo> imagem(UUID id) {
    return imagens
        .porId(Objects.requireNonNull(id))
        .map(i -> new ImagemResumo(i.id(), i.encontroId(), i.autor()));
  }

  public Optional<MensagemParaModeracao> mensagemParaModeracao(UUID id) {
    return mensagens.porId(Objects.requireNonNull(id)).map(MensagemParaModeracao::de);
  }

  public Optional<ImagemParaModeracao> imagemParaModeracao(UUID id) {
    return imagens
        .porId(Objects.requireNonNull(id))
        .map(i -> new ImagemParaModeracao(i.id(), i.encontroId(), i.autor(), i.criadaEm()));
  }

  public List<MensagemParaModeracao> ultimasDoAutorNoEncontro(
      UUID encontroId, ContaId autor, int limite) {
    Objects.requireNonNull(encontroId);
    Objects.requireNonNull(autor);
    if (limite < 1) {
      throw new IllegalArgumentException("limite deve ser positivo");
    }
    return mensagens.listarUltimasDoAutor(encontroId, autor, limite).stream()
        .map(MensagemParaModeracao::de)
        .toList();
  }
}
