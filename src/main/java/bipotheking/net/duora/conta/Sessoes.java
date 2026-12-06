package bipotheking.net.duora.conta;

import bipotheking.net.duora.conta.dominio.RepositorioDeSessoes;
import bipotheking.net.duora.conta.dominio.RepositorioDeSessoes.SessaoGravada;
import bipotheking.net.duora.conta.dominio.Token;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.nucleo.Origem;
import bipotheking.net.duora.web.CodigoWeb;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sessões de login. Cada uma vale 30 dias desde a última renovação; a renovação deslizante grava no
 * máximo uma vez a cada 24 h. O token só existe no cookie: o banco guarda o resumo. O login e cada
 * renovação gravada deixam um registro de acesso na mesma transação.
 */
@Service
public class Sessoes {

  private static final Duration DURACAO = Duration.ofDays(30);
  private static final Duration INTERVALO_DE_RENOVACAO = Duration.ofHours(24);

  private final RepositorioDeSessoes repositorio;
  private final Clock relogio;
  private final GeradorDeIds geradorDeIds;
  private final RandomGenerator aleatorio;
  private final RegistroDeAcessos acessos;
  private final TransactionTemplate transacao;
  private final List<AoEncerrarSessoes> aoEncerrar;
  private final GuardaAntesDeRevogarSessoes guardaAntesDeRevogar;
  private ContaIndisponivel contaIndisponivel = ContaIndisponivel.semMotivoEspecifico();

  Sessoes(
      RepositorioDeSessoes repositorio,
      Clock relogio,
      GeradorDeIds geradorDeIds,
      RandomGenerator aleatorio,
      RegistroDeAcessos acessos,
      TransactionTemplate transacao,
      List<AoEncerrarSessoes> aoEncerrar,
      GuardaAntesDeRevogarSessoes guardaAntesDeRevogar) {
    this.repositorio = repositorio;
    this.relogio = relogio;
    this.geradorDeIds = geradorDeIds;
    this.aleatorio = aleatorio;
    this.acessos = acessos;
    this.transacao = transacao;
    this.aoEncerrar = List.copyOf(aoEncerrar);
    this.guardaAntesDeRevogar = java.util.Objects.requireNonNull(guardaAntesDeRevogar);
  }

  @Autowired(required = false)
  void configurarContaIndisponivel(ContaIndisponivel contaIndisponivel) {
    this.contaIndisponivel = java.util.Objects.requireNonNull(contaIndisponivel);
  }

  /**
   * Abre uma sessão para a conta, registra o {@code LOGIN} vindo de {@code origem} e devolve o
   * token, que vai só para o cookie.
   */
  @Transactional
  public String abrir(ContaId conta, Origem origem) {
    Token token = Token.novo(aleatorio);
    Instant agora = relogio.instant();
    repositorio.gravar(geradorDeIds.novo(), conta, token.resumo(), agora, agora.plus(DURACAO));
    acessos.registrar(Optional.of(conta), origem, EventoDeAcesso.LOGIN);
    return token.valor();
  }

  /**
   * A sessão do token, se existir e não tiver vencido ({@code expira_em > agora}). Renova quando a
   * última renovação passou de 24 h; só a renovação gravada registra a {@code RENOVACAO} vinda de
   * {@code origem}. Só a renovação abre transação: a leitura comum não.
   */
  public Optional<SessaoAtiva> validar(String token, Origem origem) {
    Instant agora = relogio.instant();
    return repositorio
        .porResumo(Token.de(token).resumo())
        .filter(sessao -> sessao.expiraEm().isAfter(agora))
        .map(sessao ->
            new SessaoAtiva(
                sessao.id(), sessao.conta(), sessao.estado(), renovar(sessao, origem, agora)));
  }

  /**
   * Revalida o contexto autenticado dentro da transação do efeito. O chamador toma antes a guarda
   * do encontro; o SHARE da sessão impede que logout/revogação ultrapassem uma ação já autorizada.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void conferir(SessaoAtiva contexto) {
    exigirVigente(repositorio.travar(contexto.id(), contexto.conta()));
  }

  /**
   * Autoriza uma leitura ou replay com a sessão atual, sem renovação ou lock de linha. A resposta
   * pode concluir em voo após esta leitura; um efeito novo ainda deve chamar {@link #conferir}
   * depois das guardas do contexto, na transação da escrita.
   */
  public void conferirSemTravar(SessaoAtiva contexto) {
    exigirVigente(repositorio.porId(contexto.id(), contexto.conta()));
  }

  /**
   * Consulta sem lock nem renovação se a sessão informada da conta segue vigente e pertence a uma
   * conta disponível com cadastro concluído.
   */
  public boolean vigente(java.util.UUID sessaoId, ContaId conta) {
    java.util.Objects.requireNonNull(sessaoId, "sessaoId");
    java.util.Objects.requireNonNull(conta, "conta");
    return repositorio.porId(sessaoId, conta).filter(this::estaVigente).isPresent();
  }

  private boolean estaVigente(SessaoGravada atual) {
    return atual.expiraEm().isAfter(relogio.instant())
        && atual.estado().disponivel()
        && atual.estado().cadastroConcluido();
  }

  private void exigirVigente(Optional<SessaoGravada> leitura) {
    SessaoGravada atual =
        leitura.orElseThrow(
            () -> new ErroDeNegocio(CodigoWeb.NAO_AUTENTICADO, "Entre para continuar."));
    // Havendo lock, ele pode ter esperado revogação/renovação: o relógio vem depois da leitura.
    if (!atual.expiraEm().isAfter(relogio.instant())) {
      throw new ErroDeNegocio(CodigoWeb.NAO_AUTENTICADO, "Entre para continuar.");
    }
    if (!atual.estado().disponivel()) {
      throw contaIndisponivel.erro(atual.conta(), atual.estado());
    }
    if (!atual.estado().cadastroConcluido()) {
      throw new ErroDeNegocio(
          CodigoSessao.CADASTRO_INCOMPLETO, CodigoSessao.CADASTRO_INCOMPLETO.mensagem());
    }
  }

  /** Apaga a sessão do token (logout). Token desconhecido não faz nada. */
  public void encerrar(String token) {
    repositorio.apagar(Token.de(token).resumo());
  }

  /** Logout: toma a guarda da conta, apaga a sessão do token e avisa os ganchos. */
  @Transactional
  public void sair(ContaId conta, String token) {
    guardaAntesDeRevogar.travar(conta);
    encerrar(token);
    avisar(conta);
  }

  /** Toma a guarda da conta, apaga todas as sessões dela e avisa os ganchos. */
  @Transactional
  public void revogarTodas(ContaId conta) {
    guardaAntesDeRevogar.travar(conta);
    repositorio.apagarDaConta(conta);
    avisar(conta);
  }

  private void avisar(ContaId conta) {
    aoEncerrar.forEach(gancho -> gancho.encerradas(conta));
  }

  /** Só tenta gravar se a renovação venceu, no máximo uma vez a cada 24 h por sessão. */
  private boolean renovar(SessaoGravada sessao, Origem origem, Instant agora) {
    Instant limite = agora.minus(INTERVALO_DE_RENOVACAO);
    return sessao.renovadaEm().isBefore(limite)
        && Boolean.TRUE.equals(
            transacao.execute(status -> gravarRenovacao(sessao, origem, agora, limite)));
  }

  /**
   * O UPDATE condicional e o registro numa transação: o lock da linha vale até o commit, então
   * entre concorrentes só o vencedor do UPDATE registra o acesso.
   */
  private boolean gravarRenovacao(
      SessaoGravada sessao, Origem origem, Instant agora, Instant limite) {
    boolean renovada = repositorio.renovar(sessao.id(), agora, agora.plus(DURACAO), limite);
    if (renovada) {
      acessos.registrar(Optional.of(sessao.conta()), origem, EventoDeAcesso.RENOVACAO);
    }
    return renovada;
  }
}
