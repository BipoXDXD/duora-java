package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.LimitesDeContaNova;
import bipotheking.net.duora.conta.TipoDeLimiteNovo;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.dominio.RepositorioDaFila;
import bipotheking.net.duora.web.Idempotencia;
import bipotheking.net.duora.web.LimiteDeTaxa;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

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
  private final Perfis perfis;
  private final AberturaDeEncontro encontros;
  private final OcupacaoDeEncontros ocupacao;
  private final EscolhaDeCenario escolha;
  private final HistoricoDeCenarios historico;
  private final VetosDePar vetos;
  private final Fila fila;
  private final LimitesDeContaNova limitesDeContaNova;
  private final LimiteDeTaxa limiteDeTaxa;
  private final ConfigDoPareamento config;
  private final RepositorioDaFila repositorioDaFila;

  EncontrosPrivados(
      Idempotencia idempotencia,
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
      RepositorioDaFila repositorioDaFila) {
    this.idempotencia = idempotencia;
    this.perfis = perfis;
    this.encontros = encontros;
    this.ocupacao = ocupacao;
    this.escolha = escolha;
    this.historico = historico;
    this.vetos = vetos;
    this.fila = fila;
    this.limitesDeContaNova = limitesDeContaNova;
    this.limiteDeTaxa = limiteDeTaxa;
    this.config = config;
    this.repositorioDaFila = repositorioDaFila;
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
    limiteDeTaxa.consumir(LIMITE_POR_CONTA, conta.toString());
    repositorioDaFila.travarContasParaEncontro(List.of(conta));
    encontros.travarEstado();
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
    return encontros.abrirPrivado(conta, cenario);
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
    // A exclusão pode ter terminado enquanto a requisição esperava a barreira.
    if (perfis.publico(convidado).isEmpty()) {
      throw CodigoSala.PERFIL_INCOMPLETO.erro();
    }
    if (perfis.publico(criador.orElseThrow()).isEmpty()) {
      throw CodigoSala.CONVITE_INVALIDO.erro();
    }
    if (encontros.encontroAtivoDe(convidado).isPresent()) {
      throw CodigoSala.JA_EM_ENCONTRO.erro();
    }
    if (ocupacao.ativos() >= config.maximoSimultaneos()) {
      throw new CapacidadeCheia();
    }
    encontros.travarEstado();
    // O estado/convite é relido pela fachada depois da espera da guarda.
    if (perfis.publico(convidado).isEmpty()) {
      throw CodigoSala.PERFIL_INCOMPLETO.erro();
    }
    if (perfis.publico(criador.orElseThrow()).isEmpty()) {
      throw CodigoSala.CONVITE_INVALIDO.erro();
    }
    fila.desistir(convidado);
    EncontroAberto aberto = encontros.entrarPrivado(convite, convidado);
    historico.registrar(aberto.a(), aberto.cenarioId());
    historico.registrar(aberto.b(), aberto.cenarioId());
    return aberto;
  }
}
