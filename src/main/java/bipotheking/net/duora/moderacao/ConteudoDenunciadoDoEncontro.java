package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.chat.ConsultaDeChat;
import bipotheking.net.duora.chat.ConsultaDeChat.ImagemParaModeracao;
import bipotheking.net.duora.chat.ConsultaDeChat.MensagemParaModeracao;
import bipotheking.net.duora.chat.ImagensDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.ConsultaDeEncontros;
import bipotheking.net.duora.encontro.ConsultaDeEncontros.EncontroResumo;
import bipotheking.net.duora.texto.Links;
import bipotheking.net.duora.texto.SegmentoVisao;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Captura conteúdo denunciado de encontros, mensagens e imagens do chat do encontro, filtrando
 * estritamente pelo autor igual ao denunciado.
 */
@Component
public class ConteudoDenunciadoDoEncontro implements ConteudoDenunciado {

  static final int LIMITE_ITENS_ENCONTRO = 20;
  private static final Set<TipoDeContextoDenuncia> TIPOS =
      EnumSet.of(
          TipoDeContextoDenuncia.ENCONTRO,
          TipoDeContextoDenuncia.MENSAGEM_ENCONTRO,
          TipoDeContextoDenuncia.IMAGEM_ENCONTRO);

  private final ConsultaDeEncontros encontros;
  private final ConsultaDeChat chat;
  private final ImagensDoEncontro imagensDoEncontro;

  ConteudoDenunciadoDoEncontro(
      ConsultaDeEncontros encontros, ConsultaDeChat chat, ImagensDoEncontro imagensDoEncontro) {
    this.encontros = Objects.requireNonNull(encontros, "encontros");
    this.chat = Objects.requireNonNull(chat, "chat");
    this.imagensDoEncontro = Objects.requireNonNull(imagensDoEncontro, "imagensDoEncontro");
  }

  @Override
  public Set<TipoDeContextoDenuncia> tipos() {
    return TIPOS;
  }

  @Override
  public ConteudoParaRevisao capturar(ContextoDenuncia contexto, ContaId denunciado) {
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(denunciado, "denunciado");
    return switch (contexto.tipo()) {
      case ENCONTRO -> capturarEncontro(contexto.referencia(), denunciado);
      case MENSAGEM_ENCONTRO -> capturarMensagem(contexto.referencia(), denunciado);
      case IMAGEM_ENCONTRO -> capturarImagem(contexto.referencia(), denunciado);
      case CONEXAO, MENSAGEM_CONEXAO ->
          throw new IllegalArgumentException("Tipo não suportado: " + contexto.tipo());
    };
  }

  /** Apaga a imagem no encontro (registro e arquivos após commit da transação). */
  public void apagarImagem(UUID imagemId) {
    imagensDoEncontro.apagar(Objects.requireNonNull(imagemId, "imagemId"));
  }

  private ConteudoParaRevisao capturarEncontro(String encontroRef, ContaId denunciado) {
    Optional<UUID> encontroUuid = parseUuid(encontroRef);
    if (encontroUuid.isEmpty()) {
      return ConteudoParaRevisao.indisponivel("Encontro");
    }
    Optional<EncontroResumo> encontro = encontros.porId(encontroRef);
    if (encontro.isEmpty() || !encontro.get().participantes().contains(denunciado)) {
      return ConteudoParaRevisao.indisponivel("Encontro");
    }
    Optional<String> cenario = encontros.cenarioNome(encontroRef);
    List<ItemRevisado> itens =
        chat
            .ultimasDoAutorNoEncontro(encontroUuid.get(), denunciado, LIMITE_ITENS_ENCONTRO)
            .stream()
            .filter(m -> m.autor().equals(denunciado))
            .map(ConteudoDenunciadoDoEncontro::paraItem)
            .toList();
    return new ConteudoParaRevisao(true, "Encontro", cenario, itens);
  }

  private ConteudoParaRevisao capturarMensagem(String mensagemRef, ContaId denunciado) {
    Optional<MensagemParaModeracao> mensagem =
        parseUuid(mensagemRef)
            .flatMap(chat::mensagemParaModeracao)
            .filter(m -> m.autor().equals(denunciado));
    if (mensagem.isEmpty()) {
      return ConteudoParaRevisao.indisponivel("Mensagem no encontro");
    }
    MensagemParaModeracao msg = mensagem.get();
    Optional<String> cenario = encontros.cenarioNome(msg.encontroId().toString());
    return new ConteudoParaRevisao(true, "Mensagem no encontro", cenario, List.of(paraItem(msg)));
  }

  private ConteudoParaRevisao capturarImagem(String imagemRef, ContaId denunciado) {
    Optional<ImagemParaModeracao> imagem =
        parseUuid(imagemRef)
            .flatMap(chat::imagemParaModeracao)
            .filter(img -> img.autor().equals(denunciado));
    if (imagem.isEmpty()) {
      return ConteudoParaRevisao.indisponivel("Imagem no encontro");
    }
    ImagemParaModeracao img = imagem.get();
    Optional<String> cenario = encontros.cenarioNome(img.encontroId().toString());
    ItemRevisado item =
        new ItemRevisado(img.id(), "IMAGEM", List.of(), Optional.of(img.id()), img.criadaEm());
    return new ConteudoParaRevisao(true, "Imagem no encontro", cenario, List.of(item));
  }

  private static ItemRevisado paraItem(MensagemParaModeracao msg) {
    List<SegmentoVisao> segmentos =
        msg.texto() == null
            ? List.of()
            : Links.segmentar(msg.texto()).stream().map(SegmentoVisao::de).toList();
    return new ItemRevisado(
        msg.id(), msg.tipo(), segmentos, Optional.ofNullable(msg.imagemId()), msg.criadaEm());
  }

  private static Optional<UUID> parseUuid(String valor) {
    try {
      return Optional.of(UUID.fromString(valor));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }
}
