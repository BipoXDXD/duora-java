package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.DecisaoRegistrada;
import bipotheking.net.duora.conexao.dominio.DesfechoDaDecisao;
import bipotheking.net.duora.conexao.dominio.JanelaDeDecisao;
import bipotheking.net.duora.conexao.dominio.RegrasDeDecisao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeDecisoes;
import bipotheking.net.duora.conexao.dominio.Resposta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.IdiomaDaConta;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.encontro.ConsultaDeEncontros;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.moderacao.RegistroDeDecisaoAutomatica;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.PerfilPublico;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.web.Idempotencia;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Decisão privada pós-encontro com resposta idêntica para qualquer escolha (recusa invisível). */
@Service
public class Decisoes implements RegistroDeDecisaoAutomatica {

  public static final String EVENTO_CONEXAO_CRIADA = "conexao.criada";

  public record RespostaRegistrada(boolean registrada) {}

  public record EstadoDecisao(@Nullable Resposta minhaResposta, Instant prazo) {}

  public record ConexaoCriadaEvento(
      String conexaoId, String apelido, @Nullable String fotoBorradaUrl) {}

  private final RepositorioDeDecisoes repositorio;
  private final ConsultaDeEncontros encontros;
  private final Conexoes conexoes;
  private final VetosDePar vetos;
  private final Perfis perfis;
  private final Sessoes sessoes;
  private final Idempotencia idempotencia;
  private final CanalDeEventos canal;
  private final Clock relogio;
  private final TransactionTemplate transacao;
  private final GuardasDeContas guardas;
  private final AberturaDeEncontro abertura;
  private final IdiomaDaConta idiomas;

  Decisoes(
      RepositorioDeDecisoes repositorio,
      ConsultaDeEncontros encontros,
      Conexoes conexoes,
      VetosDePar vetos,
      Perfis perfis,
      Sessoes sessoes,
      Idempotencia idempotencia,
      CanalDeEventos canal,
      Clock relogio,
      TransactionTemplate transacao,
      GuardasDeContas guardas,
      AberturaDeEncontro abertura,
      IdiomaDaConta idiomas) {
    this.repositorio = repositorio;
    this.encontros = encontros;
    this.conexoes = conexoes;
    this.vetos = vetos;
    this.perfis = perfis;
    this.sessoes = sessoes;
    this.idempotencia = idempotencia;
    this.canal = canal;
    this.relogio = relogio;
    this.transacao = transacao;
    this.guardas = guardas;
    this.abertura = abertura;
    this.idiomas = idiomas;
  }

  public RespostaRegistrada responder(
      SessaoAtiva sessao,
      String encontroId,
      Resposta resposta,
      @Nullable String chaveIdempotencia) {
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(resposta, "resposta");
    UUID encontroUuid = parseUuid(encontroId);
    sessoes.conferirSemTravar(sessao);
    String escopo = "decisao:" + encontroUuid + ":" + sessao.conta().valor();
    String impressao = Resumos.sha256Hex(resposta.name());
    return idempotencia.executar(
        escopo,
        chaveIdempotencia,
        impressao,
        RespostaRegistrada.class,
        () -> registrarResposta(sessao, encontroUuid, resposta));
  }

  public void responder(String encontroId, ContaId quem, Resposta resposta) {
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(quem, "quem");
    Objects.requireNonNull(resposta, "resposta");
    UUID encontroUuid = parseUuid(encontroId);
    transacao.executeWithoutResult(_ -> aplicarResposta(encontroUuid, quem, resposta, false, null));
  }

  @Override
  public void registrarAutomatica(String encontroId, ContaId quem) {
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(quem, "quem");
    UUID encontroUuid;
    try {
      encontroUuid = UUID.fromString(encontroId);
    } catch (IllegalArgumentException _) {
      return;
    }
    ConsultaDeEncontros.EncontroResumo resumo = encontros.porId(encontroId).orElse(null);
    if (resumo == null
        || resumo.participantes().size() != 2
        || !resumo.participantes().contains(quem)) {
      return;
    }
    if (repositorio.janela(encontroUuid).isEmpty()) {
      return;
    }
    repositorio.travarEncontro(encontroUuid);
    repositorio.forcarNaoAutomatico(encontroUuid, quem, relogio.instant());
    repositorio.concluirJanela(encontroUuid);
  }

  public EstadoDecisao consultar(SessaoAtiva sessao, String encontroId) {
    Objects.requireNonNull(sessao, "sessao");
    Objects.requireNonNull(encontroId, "encontroId");
    UUID encontroUuid = parseUuid(encontroId);
    return Objects.requireNonNull(
        transacao.execute(_ -> {
          sessoes.conferir(sessao);
          exigirParticipante(encontroUuid, sessao.conta());
          JanelaDeDecisao janela =
              repositorio.janela(encontroUuid).orElseThrow(CodigoConexao.DECISAO_INEXISTENTE::erro);
          Resposta minha =
              repositorio.doEncontro(encontroUuid).stream()
                  .filter(d -> d.contaId().equals(sessao.conta()))
                  .map(DecisaoRegistrada::resposta)
                  .findFirst()
                  .orElse(null);
          return new EstadoDecisao(minha, janela.prazo());
        }));
  }

  private RespostaRegistrada registrarResposta(
      SessaoAtiva sessao, UUID encontroUuid, Resposta resposta) {
    aplicarResposta(encontroUuid, sessao.conta(), resposta, false, sessao);
    return new RespostaRegistrada(true);
  }

  private void aplicarResposta(
      UUID encontroUuid,
      ContaId quem,
      Resposta resposta,
      boolean automatica,
      @Nullable SessaoAtiva sessao) {
    ConsultaDeEncontros.EncontroResumo preliminar = exigirParticipante(encontroUuid, quem);
    guardas.travar(preliminar.participantes());
    abertura.travarEstado();
    if (sessao != null) {
      sessoes.conferir(sessao);
    }
    ConsultaDeEncontros.EncontroResumo resumo = exigirParticipante(encontroUuid, quem);
    repositorio.travarEncontro(encontroUuid);
    JanelaDeDecisao janela =
        repositorio.janela(encontroUuid).orElseThrow(CodigoConexao.DECISAO_INEXISTENTE::erro);
    boolean inseriu =
        repositorio.registrar(encontroUuid, quem, resposta, automatica, relogio.instant());
    if (!inseriu) {
      throw CodigoConexao.DECISAO_JA_REGISTRADA.erro();
    }
    aplicarDesfecho(encontroUuid, resumo.participantes(), janela.concluida());
  }

  private void aplicarDesfecho(
      UUID encontroUuid, List<ContaId> participantes, boolean janelaJaConcluida) {
    ContaId contaA = participantes.get(0);
    ContaId contaB = participantes.get(1);
    Map<ContaId, Resposta> respostas =
        repositorio.doEncontro(encontroUuid).stream()
            .collect(Collectors.toMap(DecisaoRegistrada::contaId, DecisaoRegistrada::resposta));
    DesfechoDaDecisao desfecho =
        RegrasDeDecisao.desfecho(
            Optional.ofNullable(respostas.get(contaA)), Optional.ofNullable(respostas.get(contaB)));
    switch (desfecho) {
      case PENDENTE -> {}
      case CONEXAO -> {
        if (!janelaJaConcluida) {
          ParDeContas par = ParDeContas.de(contaA, contaB);
          if (vetos.motivo(par).isPresent()) {
            repositorio.concluirJanela(encontroUuid);
            return;
          }
          UUID conexaoId = conexoes.criar(par, encontroUuid.toString());
          vetos.vetar(par, MotivoVeto.CONECTADOS);
          repositorio.concluirJanela(encontroUuid);
          publicarConexaoCriada(conexaoId, contaA, contaB);
        }
      }
      case VETO -> {
        vetos.vetar(ParDeContas.de(contaA, contaB), MotivoVeto.NAO);
        repositorio.concluirJanela(encontroUuid);
      }
      case REENCONTRO_LIBERADO -> repositorio.concluirJanela(encontroUuid);
    }
  }

  private void publicarConexaoCriada(UUID conexaoId, ContaId contaA, ContaId contaB) {
    canal.publicar(
        List.of(
            new Envio(
                contaA,
                new Evento(EVENTO_CONEXAO_CRIADA, resumoDoParceiro(conexaoId, contaB, contaA))),
            new Envio(
                contaB,
                new Evento(EVENTO_CONEXAO_CRIADA, resumoDoParceiro(conexaoId, contaA, contaB)))));
  }

  private ConexaoCriadaEvento resumoDoParceiro(UUID conexaoId, ContaId parceiro, ContaId quemLe) {
    Optional<PerfilPublico> perfil = perfis.publico(parceiro);
    String apelido =
        perfil
            .map(PerfilPublico::apelido)
            .orElseGet(() -> TextosDaConexao.SEM_APELIDO.em(idiomas.de(quemLe)));
    String foto = perfil.flatMap(PerfilPublico::fotoBorradaUrl).orElse(null);
    return new ConexaoCriadaEvento(conexaoId.toString(), apelido, foto);
  }

  private ConsultaDeEncontros.EncontroResumo exigirParticipante(UUID encontroUuid, ContaId conta) {
    return encontros
        .porId(encontroUuid.toString())
        .filter(e -> e.participantes().size() == 2 && e.participantes().contains(conta))
        .orElseThrow(CodigoConexao.DECISAO_INEXISTENTE::erro);
  }

  private static UUID parseUuid(String valor) {
    try {
      return UUID.fromString(valor);
    } catch (IllegalArgumentException _) {
      throw CodigoConexao.DECISAO_INEXISTENTE.erro();
    }
  }
}
