package bipotheking.net.duora.eventos;

import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.dominio.RepositorioDeEventos;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Apaga os eventos na transação da exclusão da conta e fecha os streams dela depois do commit: um
 * rollback deixa a conta conectada. A conta fica como lápide (a linha não sai), então o {@code on
 * delete cascade} da chave estrangeira nunca dispara sozinho.
 */
@Component
@Order(200)
class EventosAoExcluirConta implements AoExcluirConta {

  private static final Logger LOG = LoggerFactory.getLogger(EventosAoExcluirConta.class);

  private final RepositorioDeEventos repositorio;
  private final EntregaDeEventos entrega;
  private final RepositorioDeStreams streams;

  EventosAoExcluirConta(
      RepositorioDeEventos repositorio, EntregaDeEventos entrega, RepositorioDeStreams streams) {
    this.repositorio = repositorio;
    this.entrega = entrega;
    this.streams = streams;
  }

  @Override
  public void excluir(ContaId conta) {
    streams.excluir(conta);
    repositorio.apagarDaConta(conta);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            encerrar(conta);
          }
        });
  }

  /** O fencing já foi commitado; o poll remoto também observa a exclusão se este aviso falhar. */
  private void encerrar(ContaId conta) {
    try {
      entrega.encerrarLocalmente(conta);
    } catch (RuntimeException e) {
      LOG.warn(
          "Falha ao encerrar os streams locais da conta {} ({})",
          conta,
          e.getClass().getSimpleName());
    }
  }
}
