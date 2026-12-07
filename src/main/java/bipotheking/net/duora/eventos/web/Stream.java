package bipotheking.net.duora.eventos.web;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.ContextoDeStream;
import bipotheking.net.duora.eventos.EstadoInicial;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.eventos.FiltroDeEventoEfemero;
import bipotheking.net.duora.eventos.dominio.EventoGravado;
import bipotheking.net.duora.eventos.dominio.RepositorioDeEventos;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Registro;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Situacao;
import io.micrometer.core.instrument.Counter;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Uma conexão SSE aberta. Um escritor só, numa virtual thread, escreve no emissor: abre o stream
 * (reenvio pelo banco ou estado inicial), depois atende a fila. Os produtores ({@code acordar},
 * {@code efemero}) só enfileiram e nunca esperam; a fila cheia fecha o stream, e o cliente volta
 * com o último {@code id} recebido e lê o resto do banco.
 */
final class Stream {

  /** Itens na fila de um stream; além disso, o produtor estoura. */
  static final int CAPACIDADE = 100;

  /** Quantos eventos gravados uma leitura do banco traz por vez. */
  static final int LOTE = 100;

  /** Quantos eventos a abertura reenvia, no máximo; além disso, manda o estado inicial. */
  static final int REENVIO_MAXIMO = 500;

  static final String BATIMENTO = "stream.batimento";
  static final String SUBSTITUIDO = "stream.substituido";
  static final String MODERACAO_CONTA = "moderacao.conta";
  private static final String VAZIO = "{}";
  private static final Logger LOG = LoggerFactory.getLogger(Stream.class);

  /** O que o escritor faz a seguir. */
  private sealed interface Item {}

  /** Ler do banco o que veio depois do último enviado. */
  private record Puxar() implements Item {}

  private record Efemero(String nome, String dadosJson) implements Item {
    @Override
    public String toString() {
      return "Efemero[dados omitidos]";
    }
  }

  private static final class Encerrado extends IOException {
    private static final long serialVersionUID = 1L;
  }

  /** Mandar o aviso, se houver, e terminar a resposta. */
  private record Fim(@Nullable String aviso, String dadosJson, boolean terminalDeConta)
      implements Item {
    @Override
    public String toString() {
      return "Fim[dados omitidos]";
    }
  }

  private static final Puxar PUXAR = new Puxar();

  /** O que é igual para todos os streams. */
  record Ambiente(
      RepositorioDeEventos repositorio,
      RepositorioDeStreams streams,
      List<EstadoInicial> estadosIniciais,
      List<FiltroDeEventoEfemero> filtrosEfemeros,
      JsonMapper json,
      Duration batimento,
      Counter estouros) {
    Ambiente(
        RepositorioDeEventos repositorio,
        RepositorioDeStreams streams,
        List<EstadoInicial> estadosIniciais,
        JsonMapper json,
        Duration batimento,
        Counter estouros) {
      this(repositorio, streams, estadosIniciais, List.of(), json, batimento, estouros);
    }
  }

  private final ContaId conta;
  private final Registro registro;
  private final SseEmitter emissor;
  private final Ambiente ambiente;
  private final int retry;
  private final Consumer<Stream> aoConcluir;
  private final BlockingQueue<Item> fila = new ArrayBlockingQueue<>(CAPACIDADE);
  private final AtomicBoolean puxarPendente = new AtomicBoolean();
  private final AtomicBoolean aceitando = new AtomicBoolean(true);
  private final AtomicBoolean concluido = new AtomicBoolean();
  private final AtomicBoolean desregistrado = new AtomicBoolean();
  private final AtomicBoolean terminalEnviado = new AtomicBoolean();
  private final Object encerramentoLock = new Object();
  private final CountDownLatch escritorTerminou = new CountDownLatch(1);

  /** O escritor atualiza; {@code StreamsSse.verificar} lê em caso de revogação remota. */
  private volatile long ultimoEnviado;

  private volatile @Nullable Fim fimRegistrado;

  private boolean primeiroEnviado;

  Stream(
      Registro registro,
      SseEmitter emissor,
      Ambiente ambiente,
      int retry,
      Consumer<Stream> aoConcluir) {
    this.registro = registro;
    this.conta = registro.conta();
    this.emissor = emissor;
    this.ambiente = ambiente;
    this.retry = retry;
    this.aoConcluir = aoConcluir;
    emissor.onCompletion(this::concluir);
    emissor.onError(erro -> concluir());
    emissor.onTimeout(this::terminarJa);
  }

  ContaId conta() {
    return conta;
  }

  Registro registro() {
    return registro;
  }

  boolean aceitando() {
    return aceitando.get();
  }

  SseEmitter emissor() {
    return emissor;
  }

  long ultimoSeqEnviado() {
    return ultimoEnviado;
  }

  /** Começa o escritor; {@code ultimo} é o último {@code id} que o cliente diz ter recebido. */
  void iniciar(OptionalLong ultimo) {
    Thread.ofVirtual().name("eventos-sse").start(() -> escrever(ultimo));
  }

  /** Há eventos gravados novos: junta com uma leitura já pendente. */
  void acordar() {
    if (puxarPendente.compareAndSet(false, true)) {
      oferecer(PUXAR);
    }
  }

  void efemero(String nome, String dadosJson) {
    // jsonb normaliza espaços; o envelope efêmero mantém a serialização compacta anterior.
    oferecer(
        new Efemero(nome, ambiente.json().writeValueAsString(ambiente.json().readTree(dadosJson))));
  }

  /**
   * Impede novos envelopes imediatamente e aciona complete em thread independente. O writer pode
   * emitir um terminal de substituição confirmado; o término físico depende do transporte.
   */
  void encerrar(@Nullable String aviso) {
    encerrarInterno(aviso, VAZIO, false);
  }

  /**
   * Impede novos envelopes imediatamente, envia um evento terminal de conta ao escritor e encerra a
   * resposta em seguida.
   */
  void encerrarComAviso(String nome, String dadosJson) {
    Objects.requireNonNull(nome, "nome");
    Objects.requireNonNull(dadosJson, "dadosJson");
    encerrarInterno(nome, dadosJson, true);
  }

  private void encerrarInterno(@Nullable String aviso, String dadosJson, boolean terminalDeConta) {
    Fim fim = new Fim(aviso, dadosJson, terminalDeConta);
    synchronized (encerramentoLock) {
      if (!aceitando.compareAndSet(true, false)) {
        return;
      }
      this.fimRegistrado = fim;
      fila.clear();
      fila.offer(fim);
    }
    if (aviso == null) {
      desregistrar();
    }
    long esperaMs = terminalDeConta ? 500 : 100;
    // complete pode esperar o write-lock do transporte: acioná-lo nunca bloqueia a validação.
    Thread.ofVirtual()
        .name("eventos-encerramento")
        .start(() -> {
          try {
            if (aviso != null) {
              escritorTerminou.await(esperaMs, TimeUnit.MILLISECONDS);
            }
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          try {
            emissor.complete();
          } finally {
            concluir();
          }
        });
  }

  private void oferecer(Item item) {
    if (!aceitando.get()) {
      return;
    }
    if (!fila.offer(item)) {
      ambiente.estouros().increment();
      LOG.info("Fila do stream cheia: stream fechado");
      terminarJa();
    }
  }

  /** Termina a resposta agora, sem esperar o escritor (que pode estar preso no banco). */
  private void terminarJa() {
    encerrar(null);
  }

  /** A resposta acabou, por qualquer motivo: tira o stream do registro e solta o escritor. */
  private void concluir() {
    if (concluido.compareAndSet(false, true)) {
      aceitando.set(false);
      fila.clear();
      fila.offer(new Fim(null, VAZIO, false));
      desregistrar();
    }
  }

  private void desregistrar() {
    if (desregistrado.compareAndSet(false, true)) {
      aoConcluir.accept(this);
    }
  }

  private void escrever(OptionalLong ultimo) {
    try {
      abrir(ultimo);
      while (!concluido.get()) {
        Item item = fila.poll(ambiente.batimento().toMillis(), TimeUnit.MILLISECONDS);
        switch (item) {
          case null -> {
            // Reconciliação extra: o polling compartilhado já acorda os streams em até um tick.
            puxar();
            enviar(BATIMENTO, VAZIO, null);
          }
          case Puxar puxar -> {
            puxarPendente.set(false);
            puxar();
          }
          case Efemero efemero -> {
            if (efemeroPermitido(efemero.nome(), efemero.dadosJson())) {
              enviar(efemero.nome(), efemero.dadosJson(), null);
            }
          }
          case Fim fim -> {
            if (fim.aviso() != null && !concluido.get()) {
              enviarFim(fim);
            }
            if (!concluido.get()) {
              emissor.complete();
            }
            return;
          }
        }
      }
    } catch (IOException e) {
      // O cliente foi embora: nada a escrever.
      concluir();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      terminarJa();
    } catch (RuntimeException e) {
      // Depois de terminada, a resposta recusa o envio (IllegalStateException): não é falha.
      if (aceitando.get()) {
        LOG.warn("Falha no stream ({})", e.getClass().getSimpleName());
      }
      terminarJa();
    } finally {
      escritorTerminou.countDown();
      terminarJa();
      concluir();
    }
  }

  /**
   * Com um {@code ultimo} ainda guardado, reenvia o que veio depois (até {@link #REENVIO_MAXIMO});
   * senão, ou se sobrou, manda o estado inicial e segue do evento mais novo. O stream já está no
   * registro: o que for gravado depois da leitura do mais novo chega pela fila.
   */
  private void abrir(OptionalLong ultimo) throws IOException {
    verificarEnvelope(false);
    RepositorioDeEventos repositorio = ambiente.repositorio();
    OptionalLong menor = repositorio.menorSeq(conta);
    OptionalLong maior = repositorio.maiorSeq(conta);
    boolean reenviavel =
        ultimo.isPresent()
            && menor.isPresent()
            && ultimo.getAsLong() >= menor.getAsLong()
            && ultimo.getAsLong() <= maior.getAsLong();
    boolean estadoInicial = !reenviavel;
    if (reenviavel) {
      ultimoEnviado = ultimo.getAsLong();
      List<EventoGravado> lote = repositorio.depoisDe(conta, ultimoEnviado, REENVIO_MAXIMO + 1);
      for (EventoGravado gravado : lote.subList(0, Math.min(lote.size(), REENVIO_MAXIMO))) {
        enviar(gravado);
      }
      if (lote.size() > REENVIO_MAXIMO) {
        estadoInicial = true;
        maior = repositorio.maiorSeq(conta);
      }
    }
    if (estadoInicial) {
      ultimoEnviado = maior.orElse(0);
      for (EstadoInicial estado : ambiente.estadosIniciais()) {
        for (Evento evento : estado.para(conta)) {
          enviar(evento);
        }
      }
    }
    if (!primeiroEnviado) {
      verificarEnvelope(false);
      emissor.send(SseEmitter.event().reconnectTime(retry));
      primeiroEnviado = true;
    }
  }

  /** Lê do banco o que veio depois do último enviado, em lotes, até acabar. */
  private void puxar() throws IOException {
    verificarEnvelope(false);
    List<EventoGravado> lote;
    do {
      lote = ambiente.repositorio().depoisDe(conta, ultimoEnviado, LOTE);
      for (EventoGravado gravado : lote) {
        enviar(gravado);
      }
    } while (lote.size() == LOTE);
  }

  private void enviar(EventoGravado gravado) throws IOException {
    enviar(gravado.nome(), gravado.dadosJson(), gravado.seq());
    ultimoEnviado = gravado.seq();
  }

  private void enviar(Evento evento) throws IOException {
    enviar(evento.nome(), ambiente.json().writeValueAsString(evento.dados()), null);
  }

  private void enviarFim(Fim fim) throws IOException {
    if (fim.aviso() == null || concluido.get() || !terminalEnviado.compareAndSet(false, true)) {
      return;
    }
    if (fim.terminalDeConta()) {
      enviarTerminalDeConta(fim.aviso(), fim.dadosJson());
    } else {
      enviar(fim.aviso(), fim.dadosJson(), null);
    }
  }

  private void enviarTerminalPendente() throws IOException {
    Fim fim;
    synchronized (encerramentoLock) {
      fim = this.fimRegistrado;
    }
    if (fim != null && fim.terminalDeConta()) {
      enviarFim(fim);
    }
  }

  private void enviarTerminalDeConta(String nome, String dadosJson) throws IOException {
    if (concluido.get()) {
      return;
    }
    emissor.send(SseEmitter.event().name(nome).data(dadosJson));
  }

  private void enviar(String nome, String dadosJson, @Nullable Long id) throws IOException {
    verificarEnvelope(SUBSTITUIDO.equals(nome));
    SseEmitter.SseEventBuilder evento = SseEmitter.event().name(nome);
    if (id != null) {
      evento.id(Long.toString(id));
    }
    if (!primeiroEnviado) {
      evento.reconnectTime(retry);
      primeiroEnviado = true;
    }
    emissor.send(evento.data(dadosJson));
  }

  private boolean efemeroPermitido(String nome, String dadosJson) throws IOException {
    if (ambiente.filtrosEfemeros().isEmpty()) {
      return true;
    }
    verificarEnvelope(false);
    ContextoDeStream contexto =
        new ContextoDeStream(
            registro.id(),
            registro.instancia(),
            registro.conta(),
            registro.sessao(),
            registro.geracao(),
            registro.clienteId());
    for (FiltroDeEventoEfemero filtro : ambiente.filtrosEfemeros()) {
      try {
        if (!filtro.permite(contexto, nome, dadosJson)) {
          return false;
        }
      } catch (RuntimeException falha) {
        LOG.warn("Filtro de evento efêmero falhou ({})", falha.getClass().getSimpleName());
        return false;
      }
    }
    return true;
  }

  private void verificarEnvelope(boolean terminal) throws IOException {
    if (concluido.get()) {
      throw new Encerrado();
    }
    if (!terminal && !aceitando.get()) {
      enviarTerminalPendente();
      throw new Encerrado();
    }
    Situacao situacao;
    try {
      situacao = ambiente.streams().situacao(registro);
    } catch (RuntimeException falha) {
      encerrar(null);
      throw new Encerrado();
    }
    boolean permitido = terminal ? situacao == Situacao.SUBSTITUIDO : situacao == Situacao.ATIVO;
    if (!permitido) {
      if (situacao == Situacao.SUBSTITUIDO) {
        encerrar(SUBSTITUIDO);
        if (!terminal && !concluido.get() && terminalEnviado.compareAndSet(false, true)) {
          // A consulta acabou de confirmar o único terminal permitido; não há carga de domínio.
          emissor.send(SseEmitter.event().name(SUBSTITUIDO).data(VAZIO));
        }
      } else {
        Optional<EventoGravado> aviso =
            !terminal
                ? StreamsSse.avisoTerminal(ambiente.repositorio(), conta, ultimoEnviado)
                : Optional.empty();
        if (aviso.isPresent()) {
          EventoGravado evento = aviso.get();
          encerrarComAviso(evento.nome(), evento.dadosJson());
        } else {
          encerrar(null);
        }
        enviarTerminalPendente();
      }
      throw new Encerrado();
    }
    if (concluido.get()) {
      throw new Encerrado();
    }
    if (!terminal && !aceitando.get()) {
      enviarTerminalPendente();
      throw new Encerrado();
    }
  }
}
