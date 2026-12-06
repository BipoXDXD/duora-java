package bipotheking.net.duora.eventos;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.dominio.RepositorioDeEventos;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Por onde os módulos mandam eventos de tempo real às contas. O durável é gravado na transação de
 * quem publica, com a trava da conta segurada até o commit (o {@code seq} de cada conta cresce na
 * ordem do commit), e os streams só são acordados depois do commit: um rollback não grava nem avisa
 * ninguém. O efêmero usa uma mailbox SQL temporária por conexão, sem id nem replay durável.
 */
@Component
public class CanalDeEventos {

  private static final Logger LOG = LoggerFactory.getLogger(CanalDeEventos.class);

  /**
   * A ordem do {@code uuid} no PostgreSQL: os bytes sem sinal, da esquerda para a direita. Na
   * coleta a união dos destinatários é travada uma vez, depois dos efeitos; na exclusão isso inclui
   * todos os ganchos e o CAS final da conta.
   */
  private static final Comparator<ContaId> ORDEM_DO_BANCO =
      Comparator.<ContaId, Long>comparing(
              conta -> conta.valor().getMostSignificantBits(), Long::compareUnsigned)
          .thenComparing(conta -> conta.valor().getLeastSignificantBits(), Long::compareUnsigned);

  private final RepositorioDeEventos repositorio;
  private final EntregaDeEventos entrega;
  private final Clock relogio;

  CanalDeEventos(RepositorioDeEventos repositorio, EntregaDeEventos entrega, Clock relogio) {
    this.repositorio = repositorio;
    this.entrega = entrega;
    this.relogio = relogio;
  }

  /**
   * Grava os eventos na transação corrente, na ordem da lista, depois de travar cada conta em ordem
   * crescente; no commit, acorda cada conta uma vez. Lista vazia não faz nada.
   *
   * @throws org.springframework.transaction.IllegalTransactionStateException sem transação
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void publicar(List<Envio> envios) {
    if (envios.isEmpty()) {
      return;
    }
    Optional<ColetaDaTransacao> coleta = coletaAtual();
    if (coleta.isPresent()) {
      coleta.get().adicionar(envios, relogio.instant());
      return;
    }
    SortedSet<ContaId> contas = travarDestinatarios(envios);
    Instant agora = relogio.instant();
    envios.forEach(envio -> repositorio.gravar(envio.para(), envio.evento(), agora));
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            contas.forEach(CanalDeEventos.this::acordar);
          }
        });
  }

  /** Reúne publicações desta transação e trava a união de destinatários somente no beforeCommit. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void reunirNaTransacao() {
    iniciarColeta();
  }

  /** Ativado antes dos ganchos; reaproveita a coleta e exclui os avisos da própria conta. */
  void reunirNaExclusao(ContaId conta) {
    iniciarColeta().excluidas.add(conta);
  }

  private ColetaDaTransacao iniciarColeta() {
    return coletaAtual()
        .orElseGet(() -> {
          ColetaDaTransacao nova = new ColetaDaTransacao();
          TransactionSynchronizationManager.registerSynchronization(nova);
          return nova;
        });
  }

  private Optional<ColetaDaTransacao> coletaAtual() {
    return TransactionSynchronizationManager.getSynchronizations().stream()
        .filter(ColetaDaTransacao.class::isInstance)
        .map(ColetaDaTransacao.class::cast)
        .filter(coleta -> coleta.canal() == this)
        .findFirst();
  }

  private SortedSet<ContaId> travarDestinatarios(List<Envio> envios) {
    SortedSet<ContaId> contas = new TreeSet<>(ORDEM_DO_BANCO);
    envios.forEach(envio -> contas.add(envio.para()));
    contas.forEach(repositorio::travarConta);
    return contas;
  }

  private record Publicacao(Envio envio, Instant em) {}

  /**
   * A lista de sincronizações é suspensa/restaurada pelo TransactionManager em REQUIRES_NEW; não há
   * ThreadLocal próprio que possa misturar a transação interna com a coleta externa.
   */
  private final class ColetaDaTransacao implements TransactionSynchronization {

    private final Set<ContaId> excluidas = new HashSet<>();
    private final List<Publicacao> pendentes = new ArrayList<>();
    private Set<ContaId> acordar = Set.of();
    private boolean encerrada;

    CanalDeEventos canal() {
      return CanalDeEventos.this;
    }

    void adicionar(List<Envio> envios, Instant agora) {
      if (encerrada) {
        throw new IllegalStateException("Publicação após o fechamento da coleta da transação");
      }
      envios.forEach(envio -> pendentes.add(new Publicacao(envio, agora)));
    }

    @Override
    public void beforeCommit(boolean readOnly) {
      encerrada = true;
      List<Publicacao> finais =
          pendentes.stream()
              .filter(publicacao -> !excluidas.contains(publicacao.envio().para()))
              .toList();
      acordar = travarDestinatarios(finais.stream().map(Publicacao::envio).toList());
      finais.forEach(publicacao ->
          repositorio.gravar(
              publicacao.envio().para(), publicacao.envio().evento(), publicacao.em()));
    }

    @Override
    public void afterCommit() {
      acordar.forEach(CanalDeEventos.this::acordar);
    }

    @Override
    public void afterCompletion(int status) {
      pendentes.clear();
      excluidas.clear();
      acordar = Set.of();
    }
  }

  /**
   * Um evento só, como {@link #publicar(List)}.
   *
   * @throws org.springframework.transaction.IllegalTransactionStateException sem transação
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void publicar(ContaId conta, Evento evento) {
    publicar(List.of(new Envio(conta, evento)));
  }

  /** Publica em mailbox temporária dos streams existentes, sem {@code id} nem replay durável. */
  public void publicarEfemero(ContaId conta, Evento evento) {
    entrega.efemero(conta, evento);
  }

  /**
   * Publica em mailbox temporária apenas nos streams do par {@code (sessaoId, clienteId)}, sem
   * {@code id} nem replay durável.
   */
  public void publicarEfemeroParaCliente(
      ContaId conta, UUID sessaoId, UUID clienteId, Evento evento) {
    entrega.efemeroParaCliente(conta, sessaoId, clienteId, evento);
  }

  /** Se a conta tem algum stream válido em qualquer instância. */
  public boolean conectada(ContaId conta) {
    return entrega.conectada(conta);
  }

  /** Presença global consultada em lote, sem uma consulta por candidato do pareamento. */
  public Set<ContaId> conectadas(Collection<ContaId> contas) {
    return entrega.conectadas(contas);
  }

  /** Fecha os streams abertos da conta. */
  public void encerrarStreams(ContaId conta) {
    entrega.encerrar(conta);
  }

  /** Emite um evento terminal nos streams abertos e encerra os streams da conta. */
  public void encerrarStreamsComAviso(ContaId conta, Evento aviso) {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(aviso, "aviso");
    entrega.encerrarComAviso(conta, aviso);
  }

  /** Emite evento terminal e fecha os streams locais da conta (após fencing já commitado). */
  public void encerrarStreamsLocaisComAviso(ContaId conta, Evento aviso) {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(aviso, "aviso");
    entrega.encerrarLocalmenteComAviso(conta, aviso);
  }

  /** Depois do commit o evento já está gravado: uma falha aqui só atrasa a entrega. */
  private void acordar(ContaId conta) {
    try {
      entrega.acordar(conta);
    } catch (RuntimeException e) {
      LOG.warn("Falha ao acordar os streams da conta {}", conta, e);
    }
  }
}
