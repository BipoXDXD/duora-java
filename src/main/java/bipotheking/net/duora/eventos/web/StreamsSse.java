package bipotheking.net.duora.eventos.web;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.eventos.EntregaDeEventos;
import bipotheking.net.duora.eventos.EstadoInicial;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.eventos.FiltroDeEventoEfemero;
import bipotheking.net.duora.eventos.dominio.EventoGravado;
import bipotheking.net.duora.eventos.dominio.RepositorioDeEventos;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Registro;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Situacao;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

/** Emissores locais; presença, limite e autorização pertencem ao PostgreSQL compartilhado. */
@Component
public class StreamsSse implements EntregaDeEventos, SmartLifecycle {
  private static final Logger LOG = LoggerFactory.getLogger(StreamsSse.class);
  private static final int LOTE = 1000;
  private final ConcurrentMap<UUID, Stream> locais = new ConcurrentHashMap<>();
  private final ConcurrentLinkedQueue<Registro> concluidos = new ConcurrentLinkedQueue<>();
  private final ConcurrentMap<ContaId, Long> ultimosSeq = new ConcurrentHashMap<>();
  private final RepositorioDeStreams repositorio;
  private final RepositorioDeEventos eventos;
  private final Stream.Ambiente ambiente;
  private final RandomGenerator aleatorio;
  private final Duration duracaoMaxima;
  private final Duration intervalo;
  private final Duration lease;
  private final Duration validadeEfemero;
  private final Counter aberturas;
  private volatile boolean rodando;
  private volatile UUID instancia = UUID.randomUUID();
  private @Nullable ScheduledExecutorService verificacao;
  private @Nullable ScheduledExecutorService transporte;
  private long ultimaLimpeza;

  StreamsSse(
      RepositorioDeEventos eventos,
      RepositorioDeStreams repositorio,
      List<EstadoInicial> estadosIniciais,
      JsonMapper json,
      RandomGenerator aleatorio,
      MeterRegistry metricas,
      @Value("${duora.eventos.duracao-maxima}") Duration duracaoMaxima,
      @Value("${duora.eventos.batimento}") Duration batimento,
      @Value("${duora.eventos.coordenacao}") Duration intervalo,
      @Value("${duora.eventos.lease}") Duration lease,
      @Value("${duora.eventos.validade-efemero}") Duration validadeEfemero) {
    this(
        eventos,
        repositorio,
        estadosIniciais,
        List.of(),
        json,
        aleatorio,
        metricas,
        duracaoMaxima,
        batimento,
        intervalo,
        lease,
        validadeEfemero);
  }

  @Autowired
  StreamsSse(
      RepositorioDeEventos eventos,
      RepositorioDeStreams repositorio,
      List<EstadoInicial> estadosIniciais,
      List<FiltroDeEventoEfemero> filtrosEfemeros,
      JsonMapper json,
      RandomGenerator aleatorio,
      MeterRegistry metricas,
      @Value("${duora.eventos.duracao-maxima}") Duration duracaoMaxima,
      @Value("${duora.eventos.batimento}") Duration batimento,
      @Value("${duora.eventos.coordenacao}") Duration intervalo,
      @Value("${duora.eventos.lease}") Duration lease,
      @Value("${duora.eventos.validade-efemero}") Duration validadeEfemero) {
    this.eventos = eventos;
    this.repositorio = repositorio;
    this.aleatorio = aleatorio;
    this.duracaoMaxima = duracaoMaxima;
    this.intervalo = intervalo;
    this.lease = lease;
    this.validadeEfemero = validadeEfemero;
    aberturas = Counter.builder("duora.eventos.aberturas").register(metricas);
    Counter estouros = Counter.builder("duora.eventos.estouros").register(metricas);
    ambiente =
        new Stream.Ambiente(
            eventos,
            repositorio,
            List.copyOf(estadosIniciais),
            List.copyOf(filtrosEfemeros),
            json,
            batimento,
            estouros);
    Gauge.builder("duora.eventos.streams", locais, Map::size)
        .description("Streams SSE desta instância")
        .register(metricas);
  }

  /** Reserva só SQL; providers de estado inicial e rede executam depois de soltar os locks. */
  SseEmitter abrir(SessaoAtiva sessao, OptionalLong ultimo) {
    return abrir(sessao, ultimo, Optional.empty());
  }

  SseEmitter abrir(SessaoAtiva sessao, OptionalLong ultimo, Optional<UUID> clienteId) {
    UUID dono = instancia;
    if (!rodando) {
      throw indisponivel();
    }
    Registro registro =
        repositorio.abrir(
            UUID.randomUUID(), dono, sessao.conta(), sessao.id(), clienteId, lease, duracaoMaxima);
    Stream novo;
    try {
      novo =
          new Stream(
              registro, criarEmissor(), ambiente, 2000 + aleatorio.nextInt(3001), this::remover);
    } catch (RuntimeException falha) {
      liberarDepois(registro);
      throw falha;
    }
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              registrar(novo, ultimo);
            }

            @Override
            public void afterCompletion(int status) {
              if (status != STATUS_COMMITTED) {
                novo.encerrar(null);
              }
            }
          });
    } else {
      registrar(novo, ultimo);
    }
    return novo.emissor();
  }

  private void registrar(Stream novo, OptionalLong ultimo) {
    Registro registro = novo.registro();
    if (!rodando || !registro.instancia().equals(instancia)) {
      novo.encerrar(null);
      liberarDepois(registro);
      return;
    }
    locais.put(registro.id(), novo);
    if (!rodando || !registro.instancia().equals(instancia)) {
      novo.encerrar(null);
      liberarDepois(registro);
      return;
    }
    aberturas.increment();
    novo.iniciar(ultimo);
  }

  /** Não executa SQL em callback afterCommit com conexão ainda vinculada ao chamador. */
  private void liberarDepois(Registro registro) {
    Thread.ofVirtual()
        .name("eventos-liberacao")
        .start(() -> {
          try {
            repositorio.fechar(registro.instancia(), List.of(registro.id()));
          } catch (RuntimeException falha) {
            registrarFalha(falha);
          }
        });
  }

  SseEmitter criarEmissor() {
    return new SseEmitter(duracaoMaxima.toMillis());
  }

  @Override
  public void acordar(ContaId conta) {
    streamsDa(conta).forEach(Stream::acordar);
  }

  @Override
  public void efemero(ContaId conta, Evento evento) {
    try {
      repositorio.publicarEfemero(conta, evento, validadeEfemero);
    } catch (RuntimeException falha) {
      encerrarLocalmente(conta);
      registrarFalha(falha);
    }
  }

  @Override
  public void efemeroParaCliente(ContaId conta, UUID sessaoId, UUID clienteId, Evento evento) {
    repositorio.publicarEfemeroParaCliente(conta, sessaoId, clienteId, evento, validadeEfemero);
  }

  @Override
  public boolean conectada(ContaId conta) {
    return conectadas(Set.of(conta)).contains(conta);
  }

  @Override
  public Set<ContaId> conectadas(Collection<ContaId> contas) {
    try {
      return repositorio.conectadas(contas);
    } catch (RuntimeException falha) {
      contas.forEach(this::encerrarLocalmente);
      throw falha;
    }
  }

  @Override
  public void encerrar(ContaId conta) {
    repositorio.encerrar(conta);
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              encerrarLocalmente(conta);
            }
          });
    } else {
      encerrarLocalmente(conta);
    }
  }

  @Override
  public void encerrarComAviso(ContaId conta, Evento aviso) {
    String dadosJson = ambiente.json().writeValueAsString(aviso.dados());
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      repositorio.encerrar(conta);
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              encerrarLocalmenteComAviso(conta, aviso.nome(), dadosJson);
            }
          });
    } else {
      encerrarLocalmenteComAviso(conta, aviso.nome(), dadosJson);
      repositorio.encerrar(conta);
    }
  }

  @Override
  public void encerrarLocalmenteComAviso(ContaId conta, Evento aviso) {
    String dadosJson = ambiente.json().writeValueAsString(aviso.dados());
    encerrarLocalmenteComAviso(conta, aviso.nome(), dadosJson);
  }

  private void encerrarLocalmenteComAviso(ContaId conta, String nome, String dadosJson) {
    streamsDa(conta).forEach(stream -> stream.encerrarComAviso(nome, dadosJson));
  }

  @Override
  public void encerrarLocalmente(ContaId conta) {
    streamsDa(conta).forEach(stream -> stream.encerrar(null));
  }

  @Override
  public synchronized void start() {
    if (rodando) {
      return;
    }
    instancia = UUID.randomUUID();
    UUID dono = instancia;
    rodando = true;
    ultimaLimpeza = System.nanoTime();
    verificacao =
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon(true).name("eventos-validacao").factory());
    transporte =
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon(true).name("eventos-transporte").factory());
    long periodo = Math.max(1, intervalo.toMillis());
    verificacao.scheduleAtFixedRate(() -> verificar(dono), 0, periodo, TimeUnit.MILLISECONDS);
    transporte.scheduleWithFixedDelay(() -> transportar(dono), 0, periodo, TimeUnit.MILLISECONDS);
  }

  /** Fencing e complete independem da fila do writer; somente os leases desta JVM saem. */
  @Override
  public synchronized void stop() {
    if (!rodando) {
      return;
    }
    rodando = false;
    if (verificacao != null) {
      verificacao.shutdownNow();
    }
    if (transporte != null) {
      transporte.shutdownNow();
    }
    locais.values().forEach(stream -> stream.encerrar(null));
    try {
      repositorio.fecharInstancia(instancia);
    } catch (RuntimeException falha) {
      registrarFalha(falha);
    }
    ultimosSeq.clear();
  }

  @Override
  public boolean isRunning() {
    return rodando;
  }

  private void verificar(UUID dono) {
    if (!rodando || !dono.equals(instancia)) {
      return;
    }
    List<Stream> lote =
        locais.values().stream()
            .filter(stream -> stream.aceitando() && stream.registro().instancia().equals(dono))
            .toList();
    if (lote.isEmpty()) {
      return;
    }
    try {
      Map<UUID, Situacao> situacoes =
          repositorio.renovar(dono, lote.stream().map(s -> s.registro().id()).toList(), lease);
      for (Stream stream : lote) {
        Situacao situacao = situacoes.getOrDefault(stream.registro().id(), Situacao.INVALIDO);
        if (situacao == Situacao.SUBSTITUIDO) {
          stream.encerrar(Stream.SUBSTITUIDO);
        } else if (situacao == Situacao.INVALIDO) {
          Optional<EventoGravado> aviso =
              avisoTerminal(eventos, stream.conta(), stream.ultimoSeqEnviado());
          if (aviso.isPresent()) {
            EventoGravado evento = aviso.get();
            stream.encerrarComAviso(evento.nome(), evento.dadosJson());
          } else {
            stream.encerrar(null);
          }
        }
      }
    } catch (RuntimeException falha) {
      lote.forEach(stream -> stream.encerrar(null));
      registrarFalha(falha);
    }
  }

  private void transportar(UUID dono) {
    if (!rodando || !dono.equals(instancia)) {
      return;
    }
    try {
      List<UUID> removidos = new java.util.ArrayList<>();
      for (int i = 0; i < LOTE; i++) {
        Registro concluido = concluidos.poll();
        if (concluido == null) {
          break;
        }
        if (concluido.instancia().equals(dono)) {
          removidos.add(concluido.id());
        }
      }
      repositorio.fechar(dono, removidos);
      Set<ContaId> contas =
          locais.values().stream()
              .filter(Stream::aceitando)
              .map(Stream::conta)
              .collect(java.util.stream.Collectors.toUnmodifiableSet());
      if (!contas.isEmpty()) {
        eventos
            .maioresSeq(contas)
            .forEach((conta, seq) -> {
              Long anterior = ultimosSeq.put(conta, seq);
              if (anterior == null || seq > anterior) {
                acordar(conta);
              }
            });
        for (RepositorioDeStreams.Efemero efemero : repositorio.retirarEfemeros(dono, LOTE)) {
          Stream stream = locais.get(efemero.stream());
          if (stream != null) {
            stream.efemero(efemero.nome(), efemero.dadosJson());
          }
        }
      }
      ultimosSeq.keySet().retainAll(contas);
      if (System.nanoTime() - ultimaLimpeza >= Duration.ofSeconds(5).toNanos()) {
        repositorio.expirar(LOTE);
        ultimaLimpeza = System.nanoTime();
      }
    } catch (RuntimeException falha) {
      locais.values().stream()
          .filter(s -> s.registro().instancia().equals(dono))
          .forEach(stream -> stream.encerrar(null));
      registrarFalha(falha);
    }
  }

  static Optional<EventoGravado> avisoTerminal(
      RepositorioDeEventos eventos, ContaId conta, long aposSeq) {
    long cursor = aposSeq;
    @Nullable EventoGravado ultimo = null;
    while (true) {
      List<EventoGravado> lote = eventos.depoisDe(conta, cursor, Stream.LOTE);
      for (EventoGravado gravado : lote) {
        if (Stream.MODERACAO_CONTA.equals(gravado.nome())) {
          ultimo = gravado;
        }
        cursor = gravado.seq();
      }
      if (lote.size() < Stream.LOTE) {
        return Optional.ofNullable(ultimo);
      }
    }
  }

  private List<Stream> streamsDa(ContaId conta) {
    return locais.values().stream().filter(stream -> stream.conta().equals(conta)).toList();
  }

  private void remover(Stream stream) {
    if (locais.remove(stream.registro().id(), stream)) {
      concluidos.add(stream.registro());
    }
  }

  private static ResponseStatusException indisponivel() {
    return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
  }

  private static void registrarFalha(RuntimeException falha) {
    LOG.warn("Falha na coordenação dos streams ({})", falha.getClass().getSimpleName());
  }
}
