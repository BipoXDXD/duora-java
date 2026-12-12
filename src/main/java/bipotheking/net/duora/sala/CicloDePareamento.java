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
  private final ParesDaFila paresDaFila;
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
    this.paresDaFila = new ParesDaFila(repositorio, esperas, abertura, config);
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
        (encontro, linhas) -> devolvidas.addAll(paresDaFila.acompanhar(encontro, linhas, agora)));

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
      paresDaFila.sair(conta, agora, false);
      return false;
    }
    return true;
  }

  /** Quem espera com o perfil lido agora; quem não pode mais esperar sai da fila. */
  private List<Candidato> candidatos(Map<ContaId, EntradaNaFila> esperando, Instant agora) {
    tirarQuemJaEstaEmEncontro(esperando, agora);
    Map<ContaId, PerfilDeFila> prontos = perfis.paraFila(esperando.keySet());
    List<Candidato> candidatos = new ArrayList<>();
    for (EntradaNaFila entrada : List.copyOf(esperando.values())) {
      PerfilDeFila perfil = prontos.get(entrada.conta());
      if (perfil == null) {
        paresDaFila.sair(entrada.conta(), agora, false);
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
        paresDaFila.sair(conta, agora, false);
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
