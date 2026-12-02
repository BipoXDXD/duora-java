package bipotheking.net.duora.chat;

import bipotheking.net.duora.chat.dominio.ImagemDoEncontro;
import bipotheking.net.duora.chat.dominio.MensagemDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeImagensDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeMensagensDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.LimitesDeContaNova;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.conta.TipoDeLimiteNovo;
import bipotheking.net.duora.encontro.CodigoEncontro;
import bipotheking.net.duora.encontro.ConsultaDeEncontros;
import bipotheking.net.duora.encontro.SituacaoDoEncontro;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.texto.TextoDeUsuario;
import bipotheking.net.duora.web.CodigoWeb;
import bipotheking.net.duora.web.Idempotencia;
import bipotheking.net.duora.web.LimiteDeTaxa;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Envio idempotente e leitura paginada de mensagens de texto no encontro em andamento. */
@Service
public class ChatDoEncontro {

  private static final int TAMANHO_MAXIMO_MENSAGEM = 500;
  private static final int LIMITE_PAGINA = 100;
  private static final String REGRA_LIMITE = "chat-encontro";
  static final String EVENTO_MENSAGEM = "chat.encontro.mensagem";

  private final RepositorioDeMensagensDoEncontro repositorio;
  private final RepositorioDeImagensDoEncontro imagens;
  private final ConsultaDeEncontros encontros;
  private final Sessoes sessoes;
  private final LimiteDeTaxa limiteDeTaxa;
  private final LimitesDeContaNova limitesDeContaNova;
  private final Idempotencia idempotencia;
  private final CanalDeEventos canalDeEventos;
  private final GeradorDeIds geradorDeIds;
  private final Clock relogio;
  private final TransactionTemplate transacao;

  ChatDoEncontro(
      RepositorioDeMensagensDoEncontro repositorio,
      RepositorioDeImagensDoEncontro imagens,
      ConsultaDeEncontros encontros,
      Sessoes sessoes,
      LimiteDeTaxa limiteDeTaxa,
      LimitesDeContaNova limitesDeContaNova,
      Idempotencia idempotencia,
      CanalDeEventos canalDeEventos,
      GeradorDeIds geradorDeIds,
      Clock relogio,
      TransactionTemplate transacao) {
    this.repositorio = repositorio;
    this.imagens = imagens;
    this.encontros = encontros;
    this.sessoes = sessoes;
    this.limiteDeTaxa = limiteDeTaxa;
    this.limitesDeContaNova = limitesDeContaNova;
    this.idempotencia = idempotencia;
    this.canalDeEventos = canalDeEventos;
    this.geradorDeIds = geradorDeIds;
    this.relogio = relogio;
    this.transacao = transacao;
  }

  public MensagemVisao enviarTexto(
      SessaoAtiva sessao, @Nullable String textoBruto, @Nullable String chaveIdempotencia) {
    Objects.requireNonNull(sessao);
    String texto = TextoDeUsuario.validar(textoBruto, TAMANHO_MAXIMO_MENSAGEM);
    String impressao = Resumos.sha256Hex("texto:" + texto);
    return idempotencia.executar(
        "chat-encontro:" + sessao.conta().valor(),
        chaveIdempotencia,
        impressao,
        MensagemVisao.class,
        () -> enviarNaTransacao(sessao, texto));
  }

  public List<MensagemVisao> listar(SessaoAtiva sessao, long depoisSeq) {
    Objects.requireNonNull(sessao);
    if (depoisSeq < 0) {
      throw new ErroDeNegocio(
          CodigoWeb.REQUISICAO_INVALIDA, "O cursor de mensagens deve ser zero ou positivo.");
    }
    return Objects.requireNonNull(
        transacao.execute(status -> {
          sessoes.conferir(sessao);
          SituacaoDoEncontro.EmAndamento andamento = exigirEmAndamento(sessao.conta());
          List<MensagemDoEncontro> mensagens =
              repositorio.listarDepois(andamento.encontroId(), depoisSeq, LIMITE_PAGINA);
          List<UUID> imagemIds =
              mensagens.stream()
                  .map(MensagemDoEncontro::imagemId)
                  .filter(Objects::nonNull)
                  .toList();
          Map<UUID, ImagemDoEncontro> imagensPorId = imagens.porIds(imagemIds);
          Set<UUID> ocultas = imagens.ocultasPara(imagemIds, sessao.conta());
          return mensagens.stream()
              .filter(m -> m.imagemId() == null || !ocultas.contains(m.imagemId()))
              .map(mensagem ->
                  MensagemVisao.de(
                      mensagem,
                      sessao.conta(),
                      mensagem.imagemId() == null ? null : imagensPorId.get(mensagem.imagemId())))
              .toList();
        }));
  }

  private MensagemVisao enviarNaTransacao(SessaoAtiva sessao, String texto) {
    sessoes.conferir(sessao);
    limiteDeTaxa.consumir(REGRA_LIMITE, sessao.conta().valor().toString());
    SituacaoDoEncontro.EmAndamento andamento = exigirEmAndamento(sessao.conta());
    limitesDeContaNova.consumir(sessao.conta(), TipoDeLimiteNovo.MENSAGEM);
    MensagemDoEncontro salva =
        repositorio.gravarTexto(
            geradorDeIds.novo(), andamento.encontroId(), sessao.conta(), texto, relogio.instant());
    List<Envio> envios =
        andamento.participantes().stream()
            .map(destinatario ->
                new Envio(
                    destinatario,
                    new Evento(EVENTO_MENSAGEM, MensagemVisao.de(salva, destinatario))))
            .toList();
    canalDeEventos.publicar(envios);
    return MensagemVisao.de(salva, sessao.conta());
  }

  private SituacaoDoEncontro.EmAndamento exigirEmAndamento(ContaId conta) {
    return switch (encontros.situacaoParaChat(conta)) {
      case SituacaoDoEncontro.EmAndamento andamento -> andamento;
      case SituacaoDoEncontro.SemChat _ -> throw CodigoChat.ENCONTRO_SEM_CHAT.erro();
      case SituacaoDoEncontro.ForaDeEncontro _ -> throw CodigoEncontro.FORA_DE_ENCONTRO.erro();
    };
  }
}
