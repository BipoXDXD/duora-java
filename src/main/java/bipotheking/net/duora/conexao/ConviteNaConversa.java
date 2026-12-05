package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.MensagemDaConexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeMensagensDaConexao;
import bipotheking.net.duora.conexao.dominio.TipoDeMensagemDaConexao;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.encontro.ConsultaDeEncontros;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.notificacao.AvisoDeConversa;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.CodigoSala;
import bipotheking.net.duora.sala.ConvitesDeConexao;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.web.Idempotencia;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Compõe o privado JDBC com mensagem JPA e referência idempotente na mesma transação. */
@Service
public class ConviteNaConversa {

  private final RepositorioDeMensagensDaConexao mensagens;
  private final Conexoes conexoes;
  private final GuardasDeContas guardas;
  private final AberturaDeEncontro abertura;
  private final ConvitesDeConexao privados;
  private final ConsultaDeEncontros encontros;
  private final Sessoes sessoes;
  private final Idempotencia idempotencia;
  private final ChatDaConexao chat;
  private final AvisoDeConversa avisos;
  private final CanalDeEventos eventos;
  private final GeradorDeIds ids;
  private final Clock relogio;
  private final TransactionTemplate transacao;

  ConviteNaConversa(
      RepositorioDeMensagensDaConexao mensagens,
      Conexoes conexoes,
      GuardasDeContas guardas,
      AberturaDeEncontro abertura,
      ConvitesDeConexao privados,
      ConsultaDeEncontros encontros,
      Sessoes sessoes,
      Idempotencia idempotencia,
      ChatDaConexao chat,
      AvisoDeConversa avisos,
      CanalDeEventos eventos,
      GeradorDeIds ids,
      Clock relogio,
      TransactionTemplate transacao) {
    this.mensagens = mensagens;
    this.conexoes = conexoes;
    this.guardas = guardas;
    this.abertura = abertura;
    this.privados = privados;
    this.encontros = encontros;
    this.sessoes = sessoes;
    this.idempotencia = idempotencia;
    this.chat = chat;
    this.avisos = avisos;
    this.eventos = eventos;
    this.ids = ids;
    this.relogio = relogio;
    this.transacao = transacao;
  }

  public MensagemDaConexaoVisao criar(
      UUID conexaoId, SessaoAtiva sessao, String cenario, @Nullable String chave) {
    conferirSessao(sessao);
    ReferenciaDeMensagemDaConexao referencia =
        idempotencia.executar(
            "convite-conexao-criar:" + sessao.conta() + ":" + conexaoId,
            chave,
            Resumos.sha256Hex("cenario:" + cenario),
            ReferenciaDeMensagemDaConexao.class,
            () -> criarNaTransacao(conexaoId, sessao, cenario));
    return chat.resolver(referencia, sessao);
  }

  public ConviteDaConexaoVisao consultar(UUID conexaoId, String encontroId, SessaoAtiva sessao) {
    return Objects.requireNonNull(
        transacao.execute(_ -> {
          sessoes.conferir(sessao);
          MensagemDaConexao convite =
              mensagens
                  .porEncontroAutorizada(conexaoId, encontroId, sessao.conta())
                  .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
          var metadados =
              abertura
                  .convitePorId(encontroId, convite.autor())
                  .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
          return new ConviteDaConexaoVisao(metadados.cenarioId(), metadados.disponivel());
        }));
  }

  public EntradaDoConviteDeConexao aceitar(
      UUID conexaoId, SessaoAtiva sessao, String encontroId, @Nullable String chave) {
    conferirSessao(sessao);
    ReferenciaDeMensagemDaConexao referencia =
        idempotencia.executar(
            "convite-conexao-aceitar:" + sessao.conta() + ":" + conexaoId,
            chave,
            Resumos.sha256Hex("encontro:" + encontroId),
            ReferenciaDeMensagemDaConexao.class,
            () -> aceitarNaTransacao(conexaoId, sessao, encontroId));
    return resolverEntrada(referencia, sessao);
  }

  private ReferenciaDeMensagemDaConexao criarNaTransacao(
      UUID id, SessaoAtiva sessao, String cenario) {
    Conexao atual = preparar(id, sessao, false);
    var convite = privados.criarNaTransacao(sessao.conta(), cenario);
    MensagemDaConexao salva =
        mensagens.inserirConvite(
            ids.novo(), id, sessao.conta(), convite.encontroId(), relogio.instant());
    avisos.mensagemNova(
        atual.par().outro(sessao.conta()).valor(), id, salva.id(), salva.criadaEm());
    Evento evento =
        new Evento(
            "chat.conexao.mensagem",
            Map.of("conexaoId", id, "mensagemId", salva.id(), "seq", salva.seq()));
    eventos.publicar(
        List.of(new Envio(atual.par().menor(), evento), new Envio(atual.par().maior(), evento)));
    return new ReferenciaDeMensagemDaConexao(id, salva.id());
  }

  private ReferenciaDeMensagemDaConexao aceitarNaTransacao(
      UUID id, SessaoAtiva sessao, String encontroId) {
    Conexao atual = preparar(id, sessao, true);
    MensagemDaConexao convite =
        mensagens
            .porEncontroAutorizada(id, encontroId, sessao.conta())
            .filter(m ->
                !m.autor().equals(sessao.conta())
                    && atual.par().outro(sessao.conta()).equals(m.autor()))
            .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
    privados.aceitarPorIdNaTransacao(encontroId, convite.autor(), sessao.conta());
    return new ReferenciaDeMensagemDaConexao(id, convite.id());
  }

  private Conexao preparar(UUID id, SessaoAtiva sessao, boolean aceite) {
    Conexao preliminar =
        conexoes
            .ativaPorId(id, sessao.conta())
            .orElseThrow(() ->
                aceite
                    ? CodigoSala.CONVITE_INVALIDO.erro()
                    : CodigoConexao.CONEXAO_INEXISTENTE.erro());
    guardas.travar(List.of(preliminar.par().menor(), preliminar.par().maior()));
    abertura.travarEstado();
    privados.prepararNaTransacao();
    Conexao atual;
    try {
      atual = conexoes.exigirAtivaParaAtualizar(id, sessao.conta());
    } catch (ErroDeNegocio erro) {
      if (aceite && erro.codigo() == CodigoConexao.CONEXAO_INEXISTENTE) {
        throw CodigoSala.CONVITE_INVALIDO.erro();
      }
      throw erro;
    }
    sessoes.conferir(sessao);
    return atual;
  }

  private EntradaDoConviteDeConexao resolverEntrada(
      ReferenciaDeMensagemDaConexao referencia, SessaoAtiva sessao) {
    return Objects.requireNonNull(
        transacao.execute(_ -> {
          sessoes.conferir(sessao);
          MensagemDaConexao convite =
              mensagens
                  .porIdAutorizada(referencia.mensagemId(), referencia.conexaoId(), sessao.conta())
                  .filter(m ->
                      m.tipo() == TipoDeMensagemDaConexao.CONVITE
                          && !m.autor().equals(sessao.conta()))
                  .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
          String id = convite.encontroId().orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
          var metadados =
              abertura
                  .convitePorId(id, convite.autor())
                  .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
          var encontro = encontros.porId(id).orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
          if (metadados.disponivel()
              || !abertura.ativo(id)
              || encontro.participantes().size() != 2
              || !encontro.participantes().containsAll(List.of(convite.autor(), sessao.conta()))) {
            throw CodigoSala.CONVITE_INVALIDO.erro();
          }
          return new EntradaDoConviteDeConexao(id, metadados.cenarioId());
        }));
  }

  private void conferirSessao(SessaoAtiva sessao) {
    Objects.requireNonNull(sessao, "sessao");
    transacao.executeWithoutResult(_ -> sessoes.conferir(sessao));
  }
}
