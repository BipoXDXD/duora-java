package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.RepositorioDeEncontros.Presenca;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.sala.CodigoSala;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
    private final Map<String, Map<ContaId, Assento>> ativos = new HashMap<>();
    private final Map<String, Map<ContaId, Assento>> historico = new HashMap<>();
    private final Map<String, Map<Assento, Presenca>> presencas = new HashMap<>();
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
      inserir(
          id,
          origem,
          cenarioId,
          conviteResumo,
          Optional.empty(),
          retrato,
          relogio.instant(),
          Optional.empty());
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
      inserir(id, origem, cenarioId, conviteResumo, Optional.empty(), retrato, abertoEm, terminaEm);
    }

    @Override
    public void inserir(
        String id,
        Origem origem,
        String cenarioId,
        Optional<String> conviteResumo,
        Optional<String> conviteValor,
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
              conviteValor,
              0,
              retrato,
              abertoEm,
              terminaEm,
              Optional.empty(),
              Optional.empty()));
      retrato.participantes().values().forEach(p -> entrar(id, p.conta(), p.assento()));
      ativos.putIfAbsent(id, new HashMap<>());
      presencas.putIfAbsent(id, new EnumMap<>(Assento.class));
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
              atual.conviteValor(),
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
      boolean jaAtiva = ativos.values().stream().anyMatch(contas -> contas.containsKey(conta));
      if (jaAtiva) {
        throw CodigoSala.JA_EM_ENCONTRO.erro();
      }
      ativos.computeIfAbsent(id, _ -> new HashMap<>()).put(conta, assento);
      historico.computeIfAbsent(id, _ -> new HashMap<>()).put(conta, assento);
    }

    @Override
    public void registrarPresenca(String id, ContaId conta, Instant agora) {
      Assento assento = ativos.getOrDefault(id, Map.of()).get(conta);
      if (assento == null) {
        return;
      }
      Map<Assento, Presenca> mapa =
          presencas.computeIfAbsent(id, _ -> new EnumMap<>(Assento.class));
      Presenca anterior = mapa.get(assento);
      Instant chegou =
          anterior != null && anterior.chegouEm().isPresent() ? anterior.chegouEm().get() : agora;
      mapa.put(assento, new Presenca(assento, Optional.of(chegou), Optional.of(agora)));
    }

    @Override
    public Map<Assento, Presenca> presencas(String id) {
      Map<Assento, Presenca> resultado = new EnumMap<>(Assento.class);
      Map<ContaId, Assento> ativosDoEncontro = ativos.getOrDefault(id, Map.of());
      Map<Assento, Presenca> registradas = presencas.getOrDefault(id, Map.of());
      ativosDoEncontro
          .values()
          .forEach(assento -> {
            Presenca p = registradas.get(assento);
            if (p != null) {
              resultado.put(assento, p);
            }
          });
      return Map.copyOf(resultado);
    }

    @Override
    public Map<Assento, Presenca> historicoPresencas(String id) {
      return Map.copyOf(presencas.getOrDefault(id, Map.of()));
    }

    @Override
    public void sairTodos(String id) {
      ativos.computeIfAbsent(id, _ -> new HashMap<>()).clear();
    }

    @Override
    public void apagarParticipacaoDaConta(ContaId conta) {
      ativos.values().forEach(contas -> contas.remove(conta));
      historico.forEach((id, contas) -> {
        Assento assento = contas.remove(conta);
        if (assento != null) {
          Map<Assento, Presenca> mapa = presencas.get(id);
          if (mapa != null) {
            mapa.remove(assento);
          }
        }
      });
    }

    @Override
    public void redigirEstado(String id, long versaoLida, RetratoGravado redigido) {
      EncontroGravado atual = registros.get(id);
      if (atual == null || atual.encerradoEm().isEmpty() || atual.versao() != versaoLida) {
        throw new ConflitoDePersistencia();
      }
      registros.put(
          id,
          new EncontroGravado(
              atual.id(),
              atual.origem(),
              atual.cenarioId(),
              atual.conviteResumo(),
              atual.conviteValor(),
              atual.versao() + 1,
              redigido,
              atual.abertoEm(),
              atual.terminaEm(),
              atual.encerradoEm(),
              atual.motivo()));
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
          .filter(e -> e.getValue().containsKey(conta))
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
          .filter(e -> historico.getOrDefault(e.id(), Map.of()).containsKey(conta))
          .toList();
    }

    @Override
    public List<EncontroGravado> encerradosDaConta(ContaId conta) {
      return registros.values().stream()
          .filter(e -> e.encerradoEm().isPresent())
          .filter(e -> historico.getOrDefault(e.id(), Map.of()).containsKey(conta))
          .sorted(
              Comparator.comparing(EncontroGravado::abertoEm).thenComparing(EncontroGravado::id))
          .toList();
    }

    @Override
    public boolean existeEncontroAtivoOuRecente(
        ContaId uma, ContaId outra, Instant limiteEncerramento) {
      return registros.values().stream()
          .filter(
              e -> e.encerradoEm().isEmpty() || !e.encerradoEm().get().isBefore(limiteEncerramento))
          .anyMatch(e -> {
            Map<ContaId, Assento> envolvidos = historico.getOrDefault(e.id(), Map.of());
            return envolvidos.containsKey(uma) && envolvidos.containsKey(outra);
          });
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
    private final transient ThreadLocal<Deque<Transacao>> suspensas =
        ThreadLocal.withInitial(ArrayDeque::new);

    Transacoes(Memoria memoria, MemoriaDeEncontros encontros) {
      this.memoria = memoria;
      this.encontros = encontros;
    }

    private static final class Transacao implements SmartTransactionObject {
      private Map<String, RepositorioDeSalas.Registro> antes;
      private Map<String, EncontroGravado> encontrosAntes;
      private Map<String, Map<ContaId, Assento>> ativosAntes;
      private Map<String, Map<ContaId, Assento>> historicoAntes;
      private Map<String, Map<Assento, Presenca>> presencasAntes;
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
      encontros.ativos.forEach((id, contas) -> atual.ativosAntes.put(id, new HashMap<>(contas)));
      atual.historicoAntes = new HashMap<>();
      encontros.historico.forEach(
          (id, contas) -> atual.historicoAntes.put(id, new HashMap<>(contas)));
      atual.presencasAntes = new HashMap<>();
      encontros.presencas.forEach((id, mapa) ->
          atual.presencasAntes.put(
              id, mapa.isEmpty() ? new EnumMap<>(Assento.class) : new EnumMap<>(mapa)));
      atual.ativa = true;
      corrente.set(atual);
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
      Transacao atual = (Transacao) status.getTransaction();
      for (Transacao suspensa : suspensas.get()) {
        propagarMapa(atual.antes, memoria.registros, suspensa.antes);
        propagarMapa(atual.encontrosAntes, encontros.registros, suspensa.encontrosAntes);
        propagarMapaAninhado(
            atual.ativosAntes, encontros.ativos, suspensa.ativosAntes, HashMap::new);
        propagarMapaAninhado(
            atual.historicoAntes, encontros.historico, suspensa.historicoAntes, HashMap::new);
        propagarMapaAninhado(
            atual.presencasAntes,
            encontros.presencas,
            suspensa.presencasAntes,
            m -> m.isEmpty() ? new EnumMap<>(Assento.class) : new EnumMap<>(m));
      }
    }

    @Override
    protected Object doSuspend(Object transaction) {
      Transacao suspensa = (Transacao) transaction;
      corrente.remove();
      suspensas.get().push(suspensa);
      return suspensa;
    }

    @Override
    protected void doResume(Object transaction, Object suspendedResources) {
      Deque<Transacao> pilha = suspensas.get();
      if (!pilha.isEmpty()) {
        pilha.pop();
      }
      if (pilha.isEmpty()) {
        suspensas.remove();
      }
      corrente.set((Transacao) suspendedResources);
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
      Transacao atual = (Transacao) status.getTransaction();
      memoria.registros.clear();
      memoria.registros.putAll(atual.antes);
      encontros.registros.clear();
      encontros.registros.putAll(atual.encontrosAntes);
      encontros.ativos.clear();
      encontros.ativos.putAll(atual.ativosAntes);
      encontros.historico.clear();
      encontros.historico.putAll(atual.historicoAntes);
      encontros.presencas.clear();
      encontros.presencas.putAll(atual.presencasAntes);
    }

    @Override
    protected void doSetRollbackOnly(DefaultTransactionStatus status) {
      ((Transacao) status.getTransaction()).rollbackOnly = true;
    }

    @Override
    protected void doCleanupAfterCompletion(Object transaction) {
      corrente.remove();
      if (suspensas.get().isEmpty()) {
        suspensas.remove();
      }
      memoria.trava.unlock();
    }

    private static <K, V> void propagarMapa(Map<K, V> antes, Map<K, V> agora, Map<K, V> destino) {
      for (K chave : antes.keySet()) {
        if (!agora.containsKey(chave)) {
          destino.remove(chave);
        }
      }
      for (var entry : agora.entrySet()) {
        if (!Objects.equals(antes.get(entry.getKey()), entry.getValue())) {
          destino.put(entry.getKey(), entry.getValue());
        }
      }
    }

    private static <K, M extends Map<?, ?>> void propagarMapaAninhado(
        Map<K, M> antes,
        Map<K, M> agora,
        Map<K, M> destino,
        java.util.function.Function<M, M> copiadora) {
      for (K chave : antes.keySet()) {
        if (!agora.containsKey(chave)) {
          destino.remove(chave);
        }
      }
      for (var entry : agora.entrySet()) {
        if (!Objects.equals(antes.get(entry.getKey()), entry.getValue())) {
          destino.put(entry.getKey(), copiadora.apply(entry.getValue()));
        }
      }
    }
  }
}
