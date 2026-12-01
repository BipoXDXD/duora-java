package bipotheking.net.duora.eventos;

import bipotheking.net.duora.conta.AoEncerrarSessoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Fecha os streams da conta no logout e na revogação: depois de sair, nada mais chega à aba aberta.
 * Os streams são por conta, então o logout num aparelho fecha também os dos outros, que reconectam
 * com a própria sessão.
 */
@Component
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
