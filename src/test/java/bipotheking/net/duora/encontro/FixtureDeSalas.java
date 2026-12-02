package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.RetratoGravado.ParticipanteGravado;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.sala.CodigoSala;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SmartTransactionObject;
import org.springframework.transaction.support.TransactionTemplate;

/** Porta de teste explícita; a fachada e o modelo exercitados continuam os de produção. */
final class FixtureDeSalas {
  private FixtureDeSalas() {}

  static Encontros criar(Clock relogio, LimitesSala limites) {
    return ambiente(relogio, limites).salas();
  }

  record Ambiente(
      Encontros salas,
      TransactionTemplate transacao,
      Memoria repositorio,
      MemoriaDeEncontros encontros) {}

  static Ambiente ambiente(Clock relogio, LimitesSala limites) {
    Memoria memoria = new Memoria(relogio);
    MemoriaDeEncontros encontros = new MemoriaDeEncontros(relogio);
    TransactionTemplate transacao = new TransactionTemplate(new Transacoes(memoria, encontros));
    Encontros salas =
        new Encontros(
            memoria,
            encontros,
            relogio::instant,
            limites,
            LimitesDoEncontro.PADRAO,
            new CatalogoDeCenarios(List.of(Terraco.CENARIO)),
            transacao,
            new GeradorDeIds(relogio, new SecureRandom()));
    return new Ambiente(salas, transacao, memoria, encontros);
  }

  static final class MemoriaDeEncontros implements RepositorioDeEncontros {
    private final Map<String, EncontroGravado> registros = new HashMap<>();
    private final Map<String, Set<ContaId>> ativos = new HashMap<>();
    private final Clock relogio;

    MemoriaDeEncontros(Clock relogio) {
      this.relogio = relogio;
    }

    @Override
    public void inserir(
        String id,
        Origem origem,
        String cenarioId,
        Optional<String> conviteResumo,
        RetratoGravado retrato) {
      inserir(id, origem, cenarioId, conviteResumo, retrato, relogio.instant(), Optional.empty());
    }

    @Override
    public void inserir(
        String id,
        Origem origem,
        String cenarioId,
        Optional<String> conviteResumo,
        RetratoGravado retrato,
        Instant abertoEm,
        Optional<Instant> terminaEm) {
      UUID.fromString(id);
      if (conviteResumo.isPresent()
          && registros.values().stream().anyMatch(e -> conviteResumo.equals(e.conviteResumo()))) {
        throw new IllegalStateException("Convite duplicado em memória: " + id);
      }
      registros.put(
          id,
          new EncontroGravado(
              id,
              origem,
              cenarioId,
              conviteResumo,
              0,
              retrato,
              abertoEm,
              terminaEm,
              Optional.empty(),
              Optional.empty()));
      Set<ContaId> participantes = new HashSet<>();
      retrato.participantes().values().forEach(p -> entrar(id, p.conta(), p.assento()));
      ativos.putIfAbsent(id, participantes);
    }

    @Override
    public void salvar(String id, long versaoLida, RetratoGravado novo) {
      EncontroGravado atual = registros.get(id);
      if (atual == null || atual.encerradoEm().isPresent() || atual.versao() != versaoLida) {
        throw new ConflitoDePersistencia();
      }
      registros.put(
          id,
          new EncontroGravado(
              atual.id(),
              atual.origem(),
              atual.cenarioId(),
              atual.conviteResumo(),
              atual.versao() + 1,
              novo,
              atual.abertoEm(),
              atual.terminaEm(),
              atual.encerradoEm(),
              atual.motivo()));
    }

    @Override
    public void aceitarConvidado(
        String id, long versaoLida, RetratoGravado novo, ContaId convidado, Instant terminaEm) {
      EncontroGravado atual = registros.get(id);
      if (atual == null || atual.encerradoEm().isPresent() || atual.versao() != versaoLida) {
        throw new ConflitoDePersistencia();
      }
      registros.put(
          id,
          new EncontroGravado(
              atual.id(),
              atual.origem(),
              atual.cenarioId(),
              Optional.empty(),
              atual.versao() + 1,
              novo,
              atual.abertoEm(),
              Optional.of(terminaEm),
              Optional.empty(),
              Optional.empty()));
      entrar(id, convidado, Assento.B);
    }

    @Override
    public void encerrar(
        String id, long versaoLida, RetratoGravado novo, Instant encerradoEm, String motivo) {
      EncontroGravado atual = registros.get(id);
      if (atual == null || atual.encerradoEm().isPresent() || atual.versao() != versaoLida) {
        throw new ConflitoDePersistencia();
      }
      registros.put(
          id,
          new EncontroGravado(
              atual.id(),
              atual.origem(),
              atual.cenarioId(),
              Optional.empty(),
              atual.versao() + 1,
              novo,
              atual.abertoEm(),
              atual.terminaEm(),
              Optional.of(encerradoEm),
              Optional.of(motivo)));
      sairTodos(id);
    }

    @Override
    public void entrar(String id, ContaId conta, Assento assento) {
      Objects.requireNonNull(conta);
      Objects.requireNonNull(assento);
      boolean jaAtiva = ativos.values().stream().anyMatch(contas -> contas.contains(conta));
      if (jaAtiva) {
        throw CodigoSala.JA_EM_ENCONTRO.erro();
      }
      ativos.computeIfAbsent(id, _ -> new HashSet<>()).add(conta);
    }

    @Override
    public void sairTodos(String id) {
      ativos.computeIfAbsent(id, _ -> new HashSet<>()).clear();
    }

    @Override
    public void apagarParticipacaoDaConta(ContaId conta) {
      ativos.values().forEach(contas -> contas.remove(conta));
    }

    @Override
    public List<EncontroGravado> abertos() {
      return registros.values().stream()
          .filter(e -> e.encerradoEm().isEmpty())
          .sorted(
              Comparator.comparing(EncontroGravado::abertoEm).thenComparing(EncontroGravado::id))
          .toList();
    }

    @Override
    public Optional<EncontroGravado> porId(String id) {
      try {
        UUID.fromString(id);
      } catch (IllegalArgumentException invalido) {
        return Optional.empty();
      }
      return Optional.ofNullable(registros.get(id));
    }

    @Override
    public Optional<EncontroGravado> ativoDe(ContaId conta) {
      return ativos.entrySet().stream()
          .filter(e -> e.getValue().contains(conta))
          .map(e -> registros.get(e.getKey()))
          .filter(Objects::nonNull)
          .filter(e -> e.encerradoEm().isEmpty())
          .findFirst();
    }

    @Override
    public Optional<EncontroGravado> porConvite(String conviteResumo) {
      return registros.values().stream()
          .filter(e ->
              e.encerradoEm().isEmpty() && Optional.of(conviteResumo).equals(e.conviteResumo()))
          .findFirst();
    }

    @Override
    public List<EncontroGravado> abertosDaConta(ContaId conta) {
      return abertos().stream()
          .filter(e ->
              e.retrato().participantes().values().stream()
                  .map(ParticipanteGravado::conta)
                  .anyMatch(conta::equals))
          .toList();
    }
  }

  static final class Memoria implements RepositorioDeSalas {
    private final Map<String, Registro> registros = new HashMap<>();
    private final ReentrantLock trava = new ReentrantLock();
    private final Clock relogio;

    Memoria(Clock relogio) {
      this.relogio = relogio;
    }

    @Override
    public void travarEstado() {}

    @Override
    public Instant agora() {
      return relogio.instant();
    }

    @Override
    public List<Registro> todas() {
      trava.lock();
      try {
        return List.copyOf(registros.values());
      } finally {
        trava.unlock();
      }
    }

    @Override
    public Optional<Registro> porId(String id) {
      return todas().stream().filter(r -> r.id().equals(id)).findFirst();
    }

    @Override
    public Optional<Registro> porToken(String resumo) {
      return todas().stream().filter(r -> r.assentosEmitidos().containsValue(resumo)).findFirst();
    }

    @Override
    public Optional<Registro> porConvite(String tipo, String resumo) {
      return todas().stream()
          .filter(
              r -> r.tipo().equals(tipo) && r.convite() != null && r.resumoConvite().equals(resumo))
          .findFirst();
    }

    @Override
    public void gravar(Registro registro) {
      trava.lock();
      try {
        registros.put(registro.id(), registro);
      } finally {
        trava.unlock();
      }
    }

    @Override
    public void remover(String id) {
      trava.lock();
      try {
        registros.remove(id);
      } finally {
        trava.unlock();
      }
    }
  }

  private static final class Transacoes extends AbstractPlatformTransactionManager {
    private static final long serialVersionUID = 1L;
    private final transient Memoria memoria;
    private final transient MemoriaDeEncontros encontros;
    private final transient ThreadLocal<Transacao> corrente = new ThreadLocal<>();

    Transacoes(Memoria memoria, MemoriaDeEncontros encontros) {
      this.memoria = memoria;
      this.encontros = encontros;
    }

    private static final class Transacao implements SmartTransactionObject {
      private Map<String, RepositorioDeSalas.Registro> antes;
      private Map<String, EncontroGravado> encontrosAntes;
      private Map<String, Set<ContaId>> ativosAntes;
      private boolean ativa;
      private boolean rollbackOnly;

      @Override
      public boolean isRollbackOnly() {
        return rollbackOnly;
      }
    }

    @Override
    protected Object doGetTransaction() {
      Transacao existente = corrente.get();
      return existente == null ? new Transacao() : existente;
    }

    @Override
    protected boolean isExistingTransaction(Object transaction) {
      return ((Transacao) transaction).ativa;
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
      memoria.trava.lock();
      Transacao atual = (Transacao) transaction;
      atual.antes = new HashMap<>(memoria.registros);
      atual.encontrosAntes = new HashMap<>(encontros.registros);
      atual.ativosAntes = new HashMap<>();
      encontros.ativos.forEach((id, contas) -> atual.ativosAntes.put(id, new HashSet<>(contas)));
      atual.ativa = true;
      corrente.set(atual);
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {}

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
      Transacao atual = (Transacao) status.getTransaction();
      memoria.registros.clear();
      memoria.registros.putAll(atual.antes);
      encontros.registros.clear();
      encontros.registros.putAll(atual.encontrosAntes);
      encontros.ativos.clear();
      encontros.ativos.putAll(atual.ativosAntes);
    }

    @Override
    protected void doSetRollbackOnly(DefaultTransactionStatus status) {
      ((Transacao) status.getTransaction()).rollbackOnly = true;
    }

    @Override
    protected void doCleanupAfterCompletion(Object transaction) {
      corrente.remove();
      memoria.trava.unlock();
    }
  }
}
