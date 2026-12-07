package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContaResumo;
import bipotheking.net.duora.conta.LimitesDeContaNova;
import bipotheking.net.duora.conta.TipoDeLimiteNovo;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.dominio.RepositorioDaFila;
import bipotheking.net.duora.web.Idempotencia;
import bipotheking.net.duora.web.LimiteDeTaxa;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * O encontro privado: uma conta cria o convite de uso único e outra entra por ele. Os dois passos
 * são idempotentes pela {@code Idempotency-Key} e rodam numa transação: o limite de conta nova
 * volta atrás se o encontro não abre. Conta pausada cria e entra (a pausa só tira da fila). O
 * convite nunca vai para o log.
 */
@Service
public class EncontrosPrivados {

  /** Regra de limite de taxa da criação, por conta. */
  static final String LIMITE_POR_CONTA = "convite-conta";

  /**
   * O outro lado da consulta de veto quando o convite não existe: esse caminho consulta o mesmo que
   * o do par vetado, para a resposta não revelar qual dos dois aconteceu.
   */
  private static final ContaId NINGUEM = new ContaId(new UUID(0L, 0L));

  private final Idempotencia idempotencia;
  private final ConsultaDeContas contas;
  private final Perfis perfis;
  private final AberturaDeEncontro encontros;
  private final OcupacaoDeEncontros ocupacao;
  private final EscolhaDeCenario escolha;
  private final HistoricoDeCenarios historico;
  private final VetosDePar vetos;
  private final Fila fila;
  private final LimitesDeContaNova limitesDeContaNova;
  private final LimiteDeTaxa limiteDeTaxa;
  private final LimiteDeSimultaneidade limiteDeSimultaneidade;
  private final RepositorioDaFila repositorioDaFila;
  private final CanalDeEventos eventos;

  EncontrosPrivados(
      Idempotencia idempotencia,
      ConsultaDeContas contas,
      Perfis perfis,
      AberturaDeEncontro encontros,
      OcupacaoDeEncontros ocupacao,
      EscolhaDeCenario escolha,
      HistoricoDeCenarios historico,
      VetosDePar vetos,
      Fila fila,
      LimitesDeContaNova limitesDeContaNova,
      LimiteDeTaxa limiteDeTaxa,
      ConfigDoPareamento config,
      RepositorioDaFila repositorioDaFila,
      CanalDeEventos eventos) {
    this(
        idempotencia,
        contas,
        perfis,
        encontros,
        ocupacao,
        escolha,
        historico,
        vetos,
        fila,
        limitesDeContaNova,
        limiteDeTaxa,
        config::maximoSimultaneos,
        repositorioDaFila,
        eventos);
  }

  @Autowired
  EncontrosPrivados(
      Idempotencia idempotencia,
      ConsultaDeContas contas,
      Perfis perfis,
      AberturaDeEncontro encontros,
      OcupacaoDeEncontros ocupacao,
      EscolhaDeCenario escolha,
      HistoricoDeCenarios historico,
      VetosDePar vetos,
      Fila fila,
      LimitesDeContaNova limitesDeContaNova,
      LimiteDeTaxa limiteDeTaxa,
      LimiteDeSimultaneidade limiteDeSimultaneidade,
      RepositorioDaFila repositorioDaFila,
      CanalDeEventos eventos) {
    this.idempotencia = idempotencia;
    this.contas = contas;
    this.perfis = perfis;
    this.encontros = encontros;
    this.ocupacao = ocupacao;
    this.escolha = escolha;
    this.historico = historico;
    this.vetos = vetos;
    this.fila = fila;
    this.limitesDeContaNova = limitesDeContaNova;
    this.limiteDeTaxa = limiteDeTaxa;
    this.limiteDeSimultaneidade =
        Objects.requireNonNull(limiteDeSimultaneidade, "limiteDeSimultaneidade");
    this.repositorioDaFila = repositorioDaFila;
    this.eventos = eventos;
  }

  /**
   * Abre o encontro privado da conta, à espera do convidado, e a tira da fila. Sem cenário, sorteia
   * um que a conta ainda não jogou.
   *
   * @throws bipotheking.net.duora.web.LimiteExcedido mais de 20 convites na hora
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@code PERFIL_INCOMPLETO}, {@code
   *     JA_EM_ENCONTRO}, {@code CENARIO_INVALIDO} ou {@code LIMITE_DE_CONTA_NOVA}
   */
  public ConvitePrivado criar(ContaId conta, Optional<String> cenarioId, @Nullable String chave) {
    String impressao = Resumos.sha256Hex(cenarioId.map(id -> "cenario:" + id).orElse("sorteio"));
    return idempotencia.executar(
        "convite-criar:" + conta,
        chave,
        impressao,
        ConvitePrivado.class,
        () -> abrir(conta, cenarioId));
  }

  private ConvitePrivado abrir(ContaId conta, Optional<String> cenarioId) {
    repositorioDaFila.travarContasParaEncontro(List.of(conta));
    encontros.travarEstado();
    eventos.reunirNaTransacao();
    encontros.prepararPrivadosNaTransacao();
    return criarNaTransacao(conta, cenarioId);
  }

  /** Efeitos do privado; o orquestrador já adquiriu A/R antes de qualquer conexão. */
  @Transactional(propagation = Propagation.MANDATORY)
  public ConvitePrivado criarNaTransacao(ContaId conta, Optional<String> cenarioId) {
    limiteDeTaxa.consumir(LIMITE_POR_CONTA, conta.toString());
    if (perfis.publico(conta).isEmpty()) {
      throw CodigoSala.PERFIL_INCOMPLETO.erro();
    }
    if (encontros.encontroAtivoDe(conta).isPresent()) {
      throw CodigoSala.JA_EM_ENCONTRO.erro();
    }
    if (cenarioId.isPresent() && !escolha.sorteavel(cenarioId.get())) {
      throw CodigoSala.CENARIO_INVALIDO.erro();
    }
    limitesDeContaNova.consumir(conta, TipoDeLimiteNovo.CONVITE);
    fila.desistir(conta);
    String cenario = cenarioId.orElseGet(() -> escolha.sortearPara(conta));
    return encontros.abrirPrivadoNaTransacao(conta, cenario);
  }

  /**
   * Põe a conta no encontro do convite, a tira da fila e marca o cenário como jogado pelos dois.
   * Convite inexistente, usado, encerrado ou de par vetado (menos {@code CONECTADOS}) dão a mesma
   * recusa, depois das mesmas consultas.
   *
   * @throws CapacidadeCheia se todos os encontros ocupam vaga; o convite continua valendo
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@code PERFIL_INCOMPLETO}, {@code
   *     CONVITE_INVALIDO}, {@code CONVITE_PROPRIO} ou {@code JA_EM_ENCONTRO}
   */
  public EncontroAberto entrar(ContaId convidado, String convite, @Nullable String chave) {
    return idempotencia.executar(
        "convite-entrar:" + convidado,
        chave,
        Resumos.sha256Hex(convite),
        EncontroAberto.class,
        () -> aceitar(convidado, convite));
  }

  private EncontroAberto aceitar(ContaId convidado, String convite) {
    if (perfis.publico(convidado).isEmpty()) {
      throw CodigoSala.PERFIL_INCOMPLETO.erro();
    }
    Optional<ContaId> criador = encontros.criadorDoConvite(convite);
    if (criador.filter(convidado::equals).isPresent()) {
      throw CodigoSala.CONVITE_PROPRIO.erro();
    }
    Optional<MotivoVeto> veto = vetos.motivo(ParDeContas.de(convidado, criador.orElse(NINGUEM)));
    if (criador.isEmpty() || veto.filter(motivo -> motivo != MotivoVeto.CONECTADOS).isPresent()) {
      throw CodigoSala.CONVITE_INVALIDO.erro();
    }
    repositorioDaFila.travarContasParaEncontro(List.of(criador.orElseThrow(), convidado));
    encontros.travarEstado();
    eventos.reunirNaTransacao();
    encontros.prepararPrivadosNaTransacao();
    return aceitarProtegido(
        criador.orElseThrow(), convidado, () -> encontros.entrarPrivado(convite, convidado));
  }

  /** O vínculo CONVITE e o par já foram autorizados; nenhuma guarda é adquirida aqui. */
  @Transactional(propagation = Propagation.MANDATORY)
  public EncontroAberto aceitarPorIdNaTransacao(
      String encontroId, ContaId criador, ContaId convidado) {
    if (criador.equals(convidado)
        || encontros
            .convitePorId(encontroId, criador)
            .filter(AberturaDeEncontro.ConvitePorId::disponivel)
            .isEmpty()) {
      throw CodigoSala.CONVITE_INVALIDO.erro();
    }
    return aceitarProtegido(
        criador, convidado, () -> encontros.entrarPrivadoPorId(encontroId, criador, convidado));
  }

  private EncontroAberto aceitarProtegido(
      ContaId criador, ContaId convidado, Supplier<EncontroAberto> aceitar) {
    // A exclusão/moderação podem ter concluído enquanto o chamador esperava A/R.
    if (perfis.publico(convidado).isEmpty()) {
      throw CodigoSala.PERFIL_INCOMPLETO.erro();
    }
    if (perfis.publico(criador).isEmpty()
        || vetos
            .motivo(ParDeContas.de(criador, convidado))
            .filter(motivo -> motivo != MotivoVeto.CONECTADOS)
            .isPresent()
        || ambientesDiferentes(criador, convidado)) {
      throw CodigoSala.CONVITE_INVALIDO.erro();
    }
    if (encontros.encontroAtivoDe(convidado).isPresent()) {
      throw CodigoSala.JA_EM_ENCONTRO.erro();
    }
    if (ocupacao.ativos() >= limiteDeSimultaneidade.maximo()) {
      throw new CapacidadeCheia();
    }
    fila.desistir(convidado);
    EncontroAberto aberto = aceitar.get();
    historico.registrar(aberto.a(), aberto.cenarioId());
    historico.registrar(aberto.b(), aberto.cenarioId());
    return aberto;
  }

  private boolean ambientesDiferentes(ContaId criador, ContaId convidado) {
    Map<ContaId, ContaResumo> resumos = contas.porIds(List.of(criador, convidado));
    ContaResumo resumoCriador = resumos.get(criador);
    ContaResumo resumoConvidado = resumos.get(convidado);
    return resumoCriador == null
        || resumoConvidado == null
        || resumoCriador.deTeste() != resumoConvidado.deTeste();
  }
}
