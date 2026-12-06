package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.MensagemDaConexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conexao.dominio.RepositorioDeMensagensDaConexao;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.ConteudoDenunciado;
import bipotheking.net.duora.moderacao.ConteudoParaRevisao;
import bipotheking.net.duora.moderacao.ContextoDenuncia;
import bipotheking.net.duora.moderacao.ItemRevisado;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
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
 * Captura conteúdo denunciado de conexões e mensagens da conexão, trazendo exclusivamente itens
 * produzidos pela conta denunciada.
 */
@Component
public class ConteudoDenunciadoDaConexao implements ConteudoDenunciado {

  static final int LIMITE_ITENS_CONEXAO = 20;
  private static final Set<TipoDeContextoDenuncia> TIPOS =
      EnumSet.of(TipoDeContextoDenuncia.CONEXAO, TipoDeContextoDenuncia.MENSAGEM_CONEXAO);

  private final RepositorioDeConexoes conexoes;
  private final RepositorioDeMensagensDaConexao mensagens;

  ConteudoDenunciadoDaConexao(
      RepositorioDeConexoes conexoes, RepositorioDeMensagensDaConexao mensagens) {
    this.conexoes = Objects.requireNonNull(conexoes, "conexoes");
    this.mensagens = Objects.requireNonNull(mensagens, "mensagens");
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
      case CONEXAO -> capturarConexao(contexto.referencia(), denunciado);
      case MENSAGEM_CONEXAO -> capturarMensagem(contexto.referencia(), denunciado);
      case ENCONTRO, MENSAGEM_ENCONTRO, IMAGEM_ENCONTRO ->
          throw new IllegalArgumentException("Tipo não suportado: " + contexto.tipo());
    };
  }

  private ConteudoParaRevisao capturarConexao(String conexaoRef, ContaId denunciado) {
    Optional<UUID> conexaoId = parseUuid(conexaoRef);
    if (conexaoId.isEmpty() || conexoes.porIdParticipada(conexaoId.get(), denunciado).isEmpty()) {
      return ConteudoParaRevisao.indisponivel("Conversa");
    }
    List<ItemRevisado> itens =
        mensagens
            .ultimasDoAutorParaModeracao(conexaoId.get(), denunciado, LIMITE_ITENS_CONEXAO)
            .stream()
            .filter(m -> m.autor().equals(denunciado))
            .map(ConteudoDenunciadoDaConexao::paraItem)
            .toList();
    return new ConteudoParaRevisao(true, "Conversa", Optional.empty(), itens);
  }

  private ConteudoParaRevisao capturarMensagem(String mensagemRef, ContaId denunciado) {
    Optional<MensagemDaConexao> mensagem =
        parseUuid(mensagemRef)
            .flatMap(id -> mensagens.porIdParaModeracao(id, denunciado))
            .filter(m -> m.autor().equals(denunciado));
    if (mensagem.isEmpty()) {
      return ConteudoParaRevisao.indisponivel("Mensagem na conversa");
    }
    return new ConteudoParaRevisao(
        true, "Mensagem na conversa", Optional.empty(), List.of(paraItem(mensagem.get())));
  }

  private static ItemRevisado paraItem(MensagemDaConexao msg) {
    List<SegmentoVisao> segmentos =
        msg.texto()
            .map(texto -> Links.segmentar(texto).stream().map(SegmentoVisao::de).toList())
            .orElseGet(List::of);
    return new ItemRevisado(
        msg.id(), msg.tipo().name(), segmentos, Optional.empty(), msg.criadaEm());
  }

  private static Optional<UUID> parseUuid(String valor) {
    try {
      return Optional.of(UUID.fromString(valor));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }
}
