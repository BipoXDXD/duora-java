package bipotheking.net.duora.eventos;

import bipotheking.net.duora.conta.AoEncerrarSessoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Invalida os streams da conta na transação de logout/revogação e aciona o fechamento local depois
 * do commit. Impede novas autorizações de envio; bytes já em voo dependem do transporte. O logout
 * num aparelho fecha também os streams dos outros, que reconectam com a própria sessão.
 */
@Component
@Order(200)
class EventosAoEncerrarSessoes implements AoEncerrarSessoes {

  private final EntregaDeEventos entrega;
  private final RepositorioDeStreams repositorio;

  EventosAoEncerrarSessoes(EntregaDeEventos entrega, RepositorioDeStreams repositorio) {
    this.entrega = entrega;
    this.repositorio = repositorio;
  }

  @Override
  public void encerradas(ContaId conta) {
    repositorio.encerrar(conta);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            entrega.encerrarLocalmente(conta);
          }
        });
  }
}
