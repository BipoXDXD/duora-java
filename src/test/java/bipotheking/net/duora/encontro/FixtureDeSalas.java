package bipotheking.net.duora.encontro;

import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Terraco;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

  record Ambiente(Encontros salas, TransactionTemplate transacao, Memoria repositorio) {}

  static Ambiente ambiente(Clock relogio, LimitesSala limites) {
    Memoria memoria = new Memoria(relogio);
    TransactionTemplate transacao = new TransactionTemplate(new Transacoes(memoria));
    Encontros salas =
        new Encontros(
            memoria,
            relogio::instant,
            limites,
            new CatalogoDeCenarios(List.of(Terraco.CENARIO)),
            transacao);
    return new Ambiente(salas, transacao, memoria);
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
    private final transient ThreadLocal<Transacao> corrente = new ThreadLocal<>();

    Transacoes(Memoria memoria) {
      this.memoria = memoria;
    }

    private static final class Transacao implements SmartTransactionObject {
      private Map<String, RepositorioDeSalas.Registro> antes;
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
      atual.ativa = true;
      corrente.set(atual);
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {}

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
      memoria.registros.clear();
      memoria.registros.putAll(((Transacao) status.getTransaction()).antes);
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
