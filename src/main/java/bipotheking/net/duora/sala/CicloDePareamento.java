package bipotheking.net.duora.sala;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.pareamento.Candidato;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.ParPareado;
import bipotheking.net.duora.pareamento.Pareamento;
import bipotheking.net.duora.pareamento.ResultadoDoCiclo;
import bipotheking.net.duora.perfil.PerfilDeFila;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.dominio.EntradaNaFila;
import bipotheking.net.duora.sala.dominio.Espera;
import bipotheking.net.duora.sala.dominio.EstimativaDeVaga;
import bipotheking.net.duora.sala.dominio.RepositorioDaFila;
import bipotheking.net.duora.sala.dominio.RepositorioDeEsperas;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Um ciclo da fila: tira quem sumiu da tela ou deixou de poder esperar, acompanha os pares que
 * ainda não chegaram ao encontro, junta os compatíveis até a capacidade e avisa cada um. Roda numa
 * transação curta, sem chamada externa (salas compartilham o mesmo banco), e só um ciclo por vez,
 * em qualquer instância (trava consultiva do PostgreSQL).
 *
 * <p>Se a transação reverte, as salas que o ciclo abriu são canceladas, e nenhum aviso sai (os
 * eventos são gravados na mesma transação). Uma recusa conhecida da abertura (o teto de salas da
 * {@code room}, ou uma conta que perdeu o perfil público entre a leitura e a abertura) não derruba
 * o ciclo: o par fica na fila, sem veto, e o ciclo segue para o próximo par. Quem perdeu o perfil
 * sai da fila no ciclo seguinte, pela leitura dos perfis.
 */
@Service
public class CicloDePareamento {

  private static final Logger LOG = LoggerFactory.getLogger(CicloDePareamento.class);

  static final String EVENTO_PAREADO = "fila.pareado";

  /** A ordem da fila no banco: quem entrou antes e, no empate, a conta como o PostgreSQL ordena. */
  private static final Comparator<EntradaNaFila> ORDEM_DE_CHEGADA =
      Comparator.comparing(EntradaNaFila::entrouEm)
          .thenComparing(EntradaNaFila::conta, ParDeContas.ORDEM_SEM_SINAL);

  private final RepositorioDaFila repositorio;
  private final RepositorioDeEsperas esperas;
  private final Perfis perfis;
  private final Pareamento pareamento;
  private final AberturaDeEncontro abertura;
  private final OcupacaoDeEncontros ocupacao;
  private final EscolhaDeCenario escolha;
  private final HistoricoDeCenarios historico;
  private final CanalDeEventos canal;
  private final TransactionTemplate transacao;
  private final ConfigDoPareamento config;
  private final LimiteDeSimultaneidade limiteDeSimultaneidade;
  private final Clock relogio;
  private final MeterRegistry metricas;
  private final Counter pares;

  CicloDePareamento(
      RepositorioDaFila repositorio,
      RepositorioDeEsperas esperas,
      Perfis perfis,
      Pareamento pareamento,
      AberturaDeEncontro abertura,
      OcupacaoDeEncontros ocupacao,
      EscolhaDeCenario escolha,
      HistoricoDeCenarios historico,
      CanalDeEventos canal,
      TransactionTemplate transacao,
      ConfigDoPareamento config,
      Clock relogio,
      MeterRegistry metricas) {
    this(
        repositorio,
        esperas,
        perfis,
        pareamento,
        abertura,
        ocupacao,
        escolha,
        historico,
        canal,
        transacao,
        config,
        config::maximoSimultaneos,
        relogio,
        metricas);
  }

  @Autowired
  CicloDePareamento(
      RepositorioDaFila repositorio,
      RepositorioDeEsperas esperas,
      Perfis perfis,
      Pareamento pareamento,
      AberturaDeEncontro abertura,
      OcupacaoDeEncontros ocupacao,
      EscolhaDeCenario escolha,
      HistoricoDeCenarios historico,
      CanalDeEventos canal,
      TransactionTemplate transacao,
      ConfigDoPareamento config,
      LimiteDeSimultaneidade limiteDeSimultaneidade,
      Clock relogio,
      MeterRegistry metricas) {
    this.repositorio = repositorio;
    this.esperas = esperas;
    this.perfis = perfis;
    this.pareamento = pareamento;
    this.abertura = abertura;
    this.ocupacao = ocupacao;
    this.escolha = escolha;
    this.historico = historico;
    this.canal = canal;
    this.transacao = transacao;
    this.config = config;
    this.limiteDeSimultaneidade =
        Objects.requireNonNull(limiteDeSimultaneidade, "limiteDeSimultaneidade");
    this.relogio = relogio;
    this.metricas = metricas;
    this.pares =
        Counter.builder("duora.pareamento.pares")
            .description("Pares formados pelo ciclo de pareamento")
            .register(metricas);
    Gauge.builder("duora.fila.tamanho", repositorio, RepositorioDaFila::tamanho)
        .description("Contas na fila, esperando ou pareadas")
        .strongReference(true)
        .register(metricas);
  }

  /** O {@code fila.pareado}: o encontro aberto para a conta e o cenário sorteado. */
  public record Pareado(String encontroId, String cenario) {}

  /**
   * Roda um ciclo. Outro ciclo com a trava faz este voltar sem mexer em nada.
   *
   * @throws RuntimeException o que derrubou a transação (nada fica gravado e as salas abertas por
   *     este ciclo são desfeitas pelo banco)
   */
  public void executar() {
    Timer.Sample amostra = Timer.start(metricas);
    String resultado = "falha";
    try {
      boolean rodou = Boolean.TRUE.equals(transacao.execute(_ -> rodar()));
      resultado = rodou ? "ok" : "pulado";
    } finally {
      amostra.stop(
          Timer.builder("duora.pareamento.ciclo")
              .description("Duração do ciclo de pareamento")
              .tag("resultado", resultado)
              .register(metricas));
    }
  }

  private boolean rodar() {
    if (!repositorio.travarCiclo()) {
      return false;
    }
    abertura.travarEstado();
    Abertas abertas = new Abertas();
    Instant agora = relogio.instant();
    List<EntradaNaFila> lote = repositorio.travarLote(config.lote());
    Set<ContaId> conectadas = canal.conectadas(lote.stream().map(EntradaNaFila::conta).toList());

    Map<ContaId, EntradaNaFila> esperando = new LinkedHashMap<>();
    Map<String, List<EntradaNaFila>> porEncontro = new LinkedHashMap<>();
    for (EntradaNaFila entrada : lote) {
      if (entrada.pareada()) {
        porEncontro
            .computeIfAbsent(Objects.requireNonNull(entrada.encontroId()), _ -> new ArrayList<>())
            .add(entrada);
      } else if (presente(entrada, agora, conectadas)) {
        esperando.put(entrada.conta(), entrada);
      }
    }
    List<EntradaNaFila> devolvidas = new ArrayList<>();
    porEncontro.forEach(
        (encontro, linhas) -> devolvidas.addAll(acompanhar(encontro, linhas, agora)));

    List<Candidato> candidatos = candidatos(esperando, agora);
    int vagas = Math.max(0, limiteDeSimultaneidade.maximo() - ocupacao.ativos());
    ResultadoDoCiclo resultado = pareamento.parear(candidatos, vagas, agora, config.ciclo());

    List<Envio> envios = new ArrayList<>();
    for (ParPareado par : resultado.pares()) {
      abrir(par, agora, abertas)
          .ifPresent(aberto -> {
            Evento evento =
                new Evento(EVENTO_PAREADO, new Pareado(aberto.encontroId(), aberto.cenarioId()));
            envios.add(new Envio(par.a(), evento));
            envios.add(new Envio(par.b(), evento));
            esperando.remove(par.a());
            esperando.remove(par.b());
          });
    }

    tirarQuemJaEstaEmEncontro(esperando, agora);
    List<EntradaNaFila> seguemEsperando = new ArrayList<>(esperando.values());
    seguemEsperando.addAll(devolvidas);
    seguemEsperando.sort(ORDEM_DE_CHEGADA);
    Map<ContaId, EstadoNaFila> depois = estados(seguemEsperando, agora);
    envios.addAll(estadosQueMudaram(depois));
    if (!envios.isEmpty()) {
      canal.publicar(envios);
    }
    aoTerminar(abertas);
    return true;
  }

  /**
   * Um {@code fila.estado} para cada conta cujo estado não é o último gravado para ela (por
   * qualquer instância, antes ou depois de um reinício), lidos numa consulta só.
   */
  private List<Envio> estadosQueMudaram(Map<ContaId, EstadoNaFila> depois) {
    Map<ContaId, EstadoNaFila> gravados = repositorio.ultimosEstadosPublicados(depois.keySet());
    List<Envio> envios = new ArrayList<>();
    depois.forEach((conta, estado) -> {
      if (!estado.equals(gravados.get(conta))) {
        envios.add(new Envio(conta, new Evento(Fila.EVENTO_ESTADO, estado)));
      }
    });
    return envios;
  }

  /**
   * Marca ou limpa a ausência de quem espera e tira da fila quem passou da ausência máxima.
   *
   * @return se a conta continua na fila
   */
  private boolean presente(EntradaNaFila entrada, Instant agora, Set<ContaId> conectadas) {
    ContaId conta = entrada.conta();
    Instant ausenteDesde = entrada.ausenteDesde();
    if (conectadas.contains(conta)) {
      if (ausenteDesde != null) {
        repositorio.marcarAusencia(conta, null);
      }
      return true;
    }
    if (ausenteDesde == null) {
      repositorio.marcarAusencia(conta, agora);
      return true;
    }
    if (Duration.between(ausenteDesde, agora).compareTo(config.ausenciaMaxima()) > 0) {
      sair(conta, agora, false);
      return false;
    }
    return true;
  }

  /**
   * Os dois chegaram: saem da fila, com a espera gravada como pareada. O encontro sumiu (ex.:
   * reinício): os dois voltam a esperar. Passou o prazo sem os dois: o encontro é cancelado, quem
   * chegou volta a esperar e quem não chegou sai da fila, com a espera não pareada. Nenhum desses
   * casos veta o par; quem volta a esperar não grava espera.
   *
   * @return as entradas que voltaram a esperar
   */
  private List<EntradaNaFila> acompanhar(
      String encontro, List<EntradaNaFila> linhas, Instant agora) {
    if (linhas.size() < 2) {
      return repositorio
          .travarEncontro(encontro)
          .map(completas -> acompanharTravadas(encontro, completas, agora))
          .orElseGet(List::of);
    }
    return acompanharTravadas(encontro, linhas, agora);
  }

  private List<EntradaNaFila> acompanharTravadas(
      String encontro, List<EntradaNaFila> linhas, Instant agora) {
    List<ContaId> contas = linhas.stream().map(EntradaNaFila::conta).toList();
    Optional<AberturaDeEncontro.AcompanhamentoDoEncontro> encontrado =
        abertura.acompanhar(encontro, contas);
    if (encontrado.isEmpty()) {
      abertura.cancelar(encontro);
      linhas.forEach(linha -> repositorio.devolver(linha.conta()));
      return linhas.stream().map(CicloDePareamento::devolvida).toList();
    }
    AberturaDeEncontro.AcompanhamentoDoEncontro acompanhamento = encontrado.get();
    Instant pareadoEm = Objects.requireNonNull(linhas.getFirst().pareadoEm());
    boolean parCompleto = linhas.size() == 2;
    boolean todosChegaram = parCompleto && acompanhamento.presentes().containsAll(contas);
    if (todosChegaram) {
      linhas.forEach(linha -> sair(linha.conta(), pareadoEm, true));
      return List.of();
    }
    if (!acompanhamento.ativo() && !acompanhamento.canceladoPorAusencia()) {
      linhas.forEach(linha -> sair(linha.conta(), agora, false));
      return List.of();
    }
    if (acompanhamento.ativo()
        && parCompleto
        && Duration.between(pareadoEm, agora).compareTo(config.prazoParaEntrar()) <= 0) {
      return List.of();
    }
    abertura.cancelar(encontro);
    List<EntradaNaFila> devolvidas = new ArrayList<>();
    for (EntradaNaFila linha : linhas) {
      if (acompanhamento.presentes().contains(linha.conta())) {
        repositorio.devolver(linha.conta());
        devolvidas.add(devolvida(linha));
      } else {
        sair(linha.conta(), agora, false);
      }
    }
    return devolvidas;
  }

  /**
   * Tira a conta da fila e grava a espera, sem a conta, na transação do ciclo. Pareada só quando os
   * dois chegaram ao encontro, com a saída na hora do par; conta de teste não grava.
   */
  private void sair(ContaId conta, Instant saiuEm, boolean pareada) {
    repositorio
        .remover(conta)
        .filter(saida -> !saida.deTeste())
        .ifPresent(saida -> esperas.registrar(Espera.concluida(saida.entrouEm(), saiuEm, pareada)));
  }

  private static EntradaNaFila devolvida(EntradaNaFila linha) {
    return new EntradaNaFila(
        linha.conta(), linha.entrouEm(), linha.deTeste(), null, null, null, null);
  }

  /** Quem espera com o perfil lido agora; quem não pode mais esperar sai da fila. */
  private List<Candidato> candidatos(Map<ContaId, EntradaNaFila> esperando, Instant agora) {
    tirarQuemJaEstaEmEncontro(esperando, agora);
    Map<ContaId, PerfilDeFila> prontos = perfis.paraFila(esperando.keySet());
    List<Candidato> candidatos = new ArrayList<>();
    for (EntradaNaFila entrada : List.copyOf(esperando.values())) {
      PerfilDeFila perfil = prontos.get(entrada.conta());
      if (perfil == null) {
        sair(entrada.conta(), agora, false);
        esperando.remove(entrada.conta());
      } else {
        candidatos.add(Candidato.de(entrada.conta(), entrada.entrouEm(), perfil));
      }
    }
    return candidatos;
  }

  private void tirarQuemJaEstaEmEncontro(Map<ContaId, EntradaNaFila> esperando, Instant agora) {
    for (ContaId conta : List.copyOf(esperando.keySet())) {
      if (abertura.encontroAtivoDe(conta).isPresent()) {
        sair(conta, agora, false);
        esperando.remove(conta);
      }
    }
  }

  private Optional<EncontroAberto> abrir(ParPareado par, Instant agora, Abertas abertas) {
    String cenario = escolha.sortearPara(par.a(), par.b());
    EncontroAberto aberto;
    try {
      aberto = abertura.abrirPareado(par, cenario);
    } catch (ErroDeNegocio | IllegalStateException recusa) {
      LOG.warn("Par não aberto neste ciclo; segue na fila ({})", recusa.getClass().getSimpleName());
      return Optional.empty();
    }
    abertas.registrar(aberto.encontroId());
    historico.registrar(par.a(), aberto.cenarioId());
    historico.registrar(par.b(), aberto.cenarioId());
    repositorio.parear(par.a(), aberto.encontroId(), aberto.cenarioId(), agora);
    repositorio.parear(par.b(), aberto.encontroId(), aberto.cenarioId(), agora);
    return Optional.of(aberto);
  }

  /**
   * O estado de cada entrada, como {@link Fila#estado} o calcula, com as posições tiradas da ordem
   * da lista (a de chegada).
   */
  private Map<ContaId, EstadoNaFila> estados(List<EntradaNaFila> entradas, Instant agora) {
    boolean cheia = ocupacao.ativos() >= limiteDeSimultaneidade.maximo();
    List<Instant> terminos = cheia ? ocupacao.terminosPrevistos() : List.of();
    Map<ContaId, EstadoNaFila> estados = new LinkedHashMap<>();
    int posicao = 0;
    for (EntradaNaFila entrada : entradas) {
      if (entrada.pareada()) {
        estados.put(
            entrada.conta(),
            EstadoNaFila.pareado(
                Objects.requireNonNull(entrada.pareadoEm()),
                Objects.requireNonNull(entrada.encontroId()),
                Objects.requireNonNull(entrada.cenarioId())));
      } else if (!cheia) {
        estados.put(entrada.conta(), EstadoNaFila.aguardandoCompativel(entrada.entrouEm()));
      } else {
        posicao++;
        OptionalInt estimativa = EstimativaDeVaga.minutos(posicao, terminos, agora);
        estados.put(
            entrada.conta(),
            EstadoNaFila.aguardandoVaga(
                entrada.entrouEm(),
                posicao,
                estimativa.isPresent() ? estimativa.getAsInt() : null));
      }
    }
    return estados;
  }

  /** Depois do commit, conta os pares formados. */
  private void aoTerminar(Abertas abertas) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            pares.increment(abertas.quantas());
          }
        });
  }

  /** As salas abertas por este ciclo, contadas somente após commit. O rollback é do banco. */
  private final class Abertas {

    private final List<String> ids = new ArrayList<>();

    void registrar(String encontroId) {
      ids.add(encontroId);
    }

    int quantas() {
      return ids.size();
    }
  }
}
