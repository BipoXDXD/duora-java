package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.MensagemDaConexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeLeiturasDaConexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeMensagensDaConexao;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.notificacao.AvisoDeConversa;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.texto.TextoDeUsuario;
import bipotheking.net.duora.web.CodigoWeb;
import bipotheking.net.duora.web.Idempotencia;
import bipotheking.net.duora.web.LimiteDeTaxa;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Envio durável e resolução de referências com sessão e autorização atuais. */
@Service
public class ChatDaConexao {

  private final RepositorioDeMensagensDaConexao mensagens;
  private final RepositorioDeLeiturasDaConexao leituras;
  private final Conexoes conexoes;
  private final AvisoDeConversa avisos;
  private final GuardasDeContas guardas;
  private final Sessoes sessoes;
  private final LimiteDeTaxa limite;
  private final Idempotencia idempotencia;
  private final CanalDeEventos eventos;
  private final GeradorDeIds ids;
  private final Clock relogio;
  private final TransactionTemplate transacao;

  ChatDaConexao(
      RepositorioDeMensagensDaConexao mensagens,
      RepositorioDeLeiturasDaConexao leituras,
      Conexoes conexoes,
      AvisoDeConversa avisos,
      GuardasDeContas guardas,
      Sessoes sessoes,
      LimiteDeTaxa limite,
      Idempotencia idempotencia,
      CanalDeEventos eventos,
      GeradorDeIds ids,
      Clock relogio,
      TransactionTemplate transacao) {
    this.mensagens = mensagens;
    this.leituras = leituras;
    this.conexoes = conexoes;
    this.avisos = avisos;
    this.guardas = guardas;
    this.sessoes = sessoes;
    this.limite = limite;
    this.idempotencia = idempotencia;
    this.eventos = eventos;
    this.ids = ids;
    this.relogio = relogio;
    this.transacao = transacao;
  }

  public MensagemDaConexaoVisao enviar(
      UUID conexaoId, SessaoAtiva sessao, @Nullable String bruto, @Nullable String chave) {
    Objects.requireNonNull(conexaoId, "conexaoId");
    Objects.requireNonNull(sessao, "sessao");
    String texto = TextoDeUsuario.validar(bruto, 1000);
    ReferenciaDeMensagemDaConexao referencia =
        idempotencia.executar(
            "chat-conexao:" + sessao.conta().valor() + ":" + conexaoId,
            chave,
            Resumos.sha256Hex("texto:" + texto),
            ReferenciaDeMensagemDaConexao.class,
            () -> enviarNaTransacao(conexaoId, sessao, texto));
    // Também no retry: o marcador guarda somente IDs, nunca uma autorização ou um DTO anterior.
    return resolver(referencia, sessao);
  }

  public MensagemDaConexaoVisao resolver(
      ReferenciaDeMensagemDaConexao referencia, SessaoAtiva sessao) {
    Objects.requireNonNull(referencia, "referencia");
    Objects.requireNonNull(sessao, "sessao");
    return Objects.requireNonNull(
        transacao.execute(status -> {
          sessoes.conferir(sessao);
          MensagemDaConexao mensagem =
              mensagens
                  .porIdAutorizada(referencia.mensagemId(), referencia.conexaoId(), sessao.conta())
                  .orElseThrow(CodigoConexao.CONEXAO_INEXISTENTE::erro);
          return MensagemDaConexaoVisao.de(mensagem, sessao.conta());
        }));
  }

  public List<MensagemDaConexaoVisao> listar(
      UUID conexaoId,
      SessaoAtiva sessao,
      @Nullable Long antes,
      @Nullable Long depois,
      @Nullable Integer limite) {
    Objects.requireNonNull(conexaoId, "conexaoId");
    Objects.requireNonNull(sessao, "sessao");
    if ((antes != null && depois != null)
        || (antes != null && antes <= 0)
        || (depois != null && depois < 0)) {
      throw CodigoWeb.corpoInvalido();
    }
    int tamanho = limite == null ? depois == null ? 30 : 100 : limite;
    if (tamanho < 1 || tamanho > (depois == null ? 50 : 100)) {
      throw CodigoWeb.corpoInvalido();
    }
    return Objects.requireNonNull(
        transacao.execute(_ -> {
          sessoes.conferir(sessao);
          List<MensagemDaConexao> pagina =
              depois != null
                  ? mensagens.depois(conexaoId, sessao.conta(), depois, tamanho)
                  : antes != null
                      ? mensagens.antes(conexaoId, sessao.conta(), antes, tamanho)
                      : mensagens.ultimas(conexaoId, sessao.conta(), tamanho);
          return pagina.stream()
              .map(mensagem -> MensagemDaConexaoVisao.de(mensagem, sessao.conta()))
              .toList();
        }));
  }

  public void marcarLidas(UUID conexaoId, SessaoAtiva sessao, long ate) {
    Objects.requireNonNull(conexaoId, "conexaoId");
    Objects.requireNonNull(sessao, "sessao");
    transacao.executeWithoutResult(status -> {
      Conexao preliminar =
          conexoes
              .ativaPorId(conexaoId, sessao.conta())
              .orElseThrow(CodigoConexao.CONEXAO_INEXISTENTE::erro);
      guardas.travar(List.of(preliminar.par().menor(), preliminar.par().maior()));
      conexoes.exigirAtivaParaAtualizar(conexaoId, sessao.conta());
      sessoes.conferir(sessao);
      if (leituras.avancar(conexaoId, sessao.conta(), ate, relogio.instant())) {
        eventos.publicar(
            List.of(
                new Envio(
                    sessao.conta(),
                    new Evento("chat.conexao.lida", Map.of("conexaoId", conexaoId, "ate", ate)))));
      }
    });
  }

  private ReferenciaDeMensagemDaConexao enviarNaTransacao(
      UUID conexaoId, SessaoAtiva sessao, String texto) {
    Conexao preliminar =
        conexoes
            .ativaPorId(conexaoId, sessao.conta())
            .orElseThrow(CodigoConexao.CONEXAO_INEXISTENTE::erro);
    guardas.travar(List.of(preliminar.par().menor(), preliminar.par().maior()));
    Conexao atual = conexoes.exigirAtivaParaAtualizar(conexaoId, sessao.conta());
    sessoes.conferir(sessao);
    limite.consumir("chat-conexao", sessao.conta().valor().toString());
    MensagemDaConexao salva =
        mensagens.inserirTexto(ids.novo(), conexaoId, sessao.conta(), texto, relogio.instant());
    avisos.mensagemNova(
        atual.par().outro(sessao.conta()).valor(), conexaoId, salva.id(), salva.criadaEm());
    Evento evento =
        new Evento(
            "chat.conexao.mensagem",
            Map.of("conexaoId", conexaoId, "mensagemId", salva.id(), "seq", salva.seq()));
    eventos.publicar(
        List.of(new Envio(atual.par().menor(), evento), new Envio(atual.par().maior(), evento)));
    return new ReferenciaDeMensagemDaConexao(conexaoId, salva.id());
  }
}
