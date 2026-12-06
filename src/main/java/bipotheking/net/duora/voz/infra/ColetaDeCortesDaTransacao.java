package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.voz.ContextoDeVoz;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Fila transacional por instância de {@link TransactionSynchronization} para reunir cortes de voz
 * sem {@code ThreadLocal} compartilhado, isolando {@code REQUIRES_NEW} e preservando rollback.
 */
@Component
class ColetaDeCortesDaTransacao {

  private enum Estado {
    COLETANDO,
    DRENANDO,
    DRENADA
  }

  void reunir() {
    Registro atual =
        registroAtual()
            .orElseGet(() -> {
              Registro novo = new Registro();
              TransactionSynchronizationManager.registerSynchronization(novo);
              return novo;
            });
    atual.reunir();
  }

  boolean enfileirarContexto(ContextoDeVoz contexto) {
    Optional<Registro> atual = registroAtual();
    if (atual.isEmpty()) {
      return false;
    }
    atual.get().adicionarContexto(contexto);
    return true;
  }

  boolean enfileirarConta(ContaId conta) {
    Optional<Registro> atual = registroAtual();
    if (atual.isEmpty()) {
      return false;
    }
    atual.get().adicionarConta(conta);
    return true;
  }

  int drenar(BiFunction<Set<ContextoDeVoz>, Set<ContaId>, Integer> executor) {
    Optional<Registro> atual = registroAtual();
    if (atual.isEmpty()) {
      return 0;
    }
    return atual.get().drenar(executor);
  }

  private Optional<Registro> registroAtual() {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      return Optional.empty();
    }
    return TransactionSynchronizationManager.getSynchronizations().stream()
        .filter(Registro.class::isInstance)
        .map(Registro.class::cast)
        .filter(r -> r.dono() == this)
        .findFirst();
  }

  private final class Registro implements TransactionSynchronization {

    private Estado estado = Estado.COLETANDO;
    private int profundidade;
    private final Set<ContextoDeVoz> contextos = new LinkedHashSet<>();
    private final Set<ContaId> contas = new LinkedHashSet<>();
    private final Set<ContextoDeVoz> contextosDrenados = new LinkedHashSet<>();
    private final Set<ContaId> contasDrenadas = new LinkedHashSet<>();

    ColetaDeCortesDaTransacao dono() {
      return ColetaDeCortesDaTransacao.this;
    }

    void reunir() {
      if (estado != Estado.COLETANDO) {
        throw new IllegalStateException("Coleta de cortes de voz já encerrada na transação");
      }
      profundidade++;
    }

    void adicionarContexto(ContextoDeVoz contexto) {
      if (estado == Estado.DRENANDO) {
        throw new IllegalStateException("Corte de contexto durante drenagem de voz");
      }
      if (estado == Estado.DRENADA) {
        if (contextosDrenados.contains(contexto)) {
          return;
        }
        throw new IllegalStateException("Novo corte de contexto após drenagem da transação");
      }
      contextos.add(contexto);
    }

    void adicionarConta(ContaId conta) {
      if (estado == Estado.DRENANDO) {
        throw new IllegalStateException("Corte de conta durante drenagem de voz");
      }
      if (estado == Estado.DRENADA) {
        if (contasDrenadas.contains(conta)) {
          return;
        }
        throw new IllegalStateException("Novo corte de conta após drenagem da transação");
      }
      contas.add(conta);
    }

    int drenar(BiFunction<Set<ContextoDeVoz>, Set<ContaId>, Integer> executor) {
      if (estado == Estado.DRENADA) {
        return 0;
      }
      if (estado == Estado.DRENANDO) {
        throw new IllegalStateException("Reentrada durante drenagem de cortes de voz");
      }
      if (profundidade > 0) {
        profundidade--;
      }
      if (profundidade > 0) {
        return 0;
      }
      estado = Estado.DRENANDO;
      Set<ContextoDeVoz> loteContextos = Set.copyOf(contextos);
      Set<ContaId> loteContas = Set.copyOf(contas);
      contextosDrenados.addAll(loteContextos);
      contasDrenadas.addAll(loteContas);
      contextos.clear();
      contas.clear();
      int encerradas = executor.apply(loteContextos, loteContas);
      estado = Estado.DRENADA;
      return encerradas;
    }

    @Override
    public void beforeCommit(boolean readOnly) {
      if (!readOnly && estado == Estado.COLETANDO) {
        throw new IllegalStateException("Coleta de cortes de voz não foi drenada antes do commit");
      }
    }

    @Override
    public void afterCompletion(int status) {
      contextos.clear();
      contas.clear();
      contextosDrenados.clear();
      contasDrenadas.clear();
      profundidade = 0;
    }
  }
}
