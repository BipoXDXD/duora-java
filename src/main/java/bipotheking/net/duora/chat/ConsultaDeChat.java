package bipotheking.net.duora.chat;

import bipotheking.net.duora.chat.dominio.RepositorioDeImagensDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeMensagensDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Porta pública somente-leitura para outros módulos resolverem referências de mensagens e imagens.
 */
@Component
public class ConsultaDeChat {

  public record MensagemResumo(UUID id, UUID encontroId, ContaId autor) {}

  public record ImagemResumo(UUID id, UUID encontroId, ContaId autor) {}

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
}
