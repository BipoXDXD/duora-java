package bipotheking.net.duora.conta;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Gancho e ouvinte de teste para {@link BanimentoDeContas} e {@code Banimentos}, permitindo
 * inspecionar chamadas na transação e simular falhas para provar rollback completo.
 */
@Component
public class GanchoDeBanimentoDeTeste implements AoBanirConta {

  public record Chamada(ContaId conta, boolean emTransacao) {}

  private final List<Chamada> chamadas = new CopyOnWriteArrayList<>();
  private final AtomicReference<Consumer<ContaId>> proximaNoGancho = new AtomicReference<>();
  private final AtomicBoolean falharNoEvento = new AtomicBoolean();
  private final Sessoes sessoes;

  GanchoDeBanimentoDeTeste(Sessoes sessoes) {
    this.sessoes = sessoes;
  }

  @Override
  public void aoBanir(ContaId conta) {
    chamadas.add(new Chamada(conta, TransactionSynchronizationManager.isActualTransactionActive()));
    Consumer<ContaId> acao = proximaNoGancho.getAndSet(null);
    if (acao != null) {
      acao.accept(conta);
    }
  }

  @EventListener
  void aoEventoBanida(ContaBanida evento) {
    if (falharNoEvento.getAndSet(false)) {
      throw new IllegalStateException("Falha simulada no ouvinte de ContaBanida");
    }
  }

  public void falharNoGanchoNaProxima() {
    proximaNoGancho.set(conta -> {
      sessoes.revogarTodas(conta);
      throw new IllegalStateException("Falha simulada no gancho de banimento");
    });
  }

  public void falharNoEventoNaProxima() {
    falharNoEvento.set(true);
  }

  public List<Chamada> chamadas() {
    return List.copyOf(chamadas);
  }

  public void esquecer() {
    chamadas.clear();
    proximaNoGancho.set(null);
    falharNoEvento.set(false);
  }
}
