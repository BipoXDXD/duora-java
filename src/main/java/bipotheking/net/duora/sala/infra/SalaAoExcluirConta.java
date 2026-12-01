package bipotheking.net.duora.sala.infra;

import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Apaga o que {@code sala} guarda da conta na exclusão. A conta fica como lápide (a linha não sai),
 * então o {@code on delete cascade} das chaves estrangeiras nunca dispara sozinho. O encontro ativo
 * da conta, que vive em memória (pareado, privado ou convite à espera de quem foi convidado), é
 * cancelado depois do commit: se a exclusão voltar atrás, ele continua.
 */
@Component
class SalaAoExcluirConta implements AoExcluirConta {

  private static final Logger LOG = LoggerFactory.getLogger(SalaAoExcluirConta.class);

  private final JdbcClient jdbc;
  private final AberturaDeEncontro abertura;

  SalaAoExcluirConta(JdbcClient jdbc, AberturaDeEncontro abertura) {
    this.jdbc = jdbc;
    this.abertura = abertura;
  }

  @Override
  public void excluir(ContaId conta) {
    jdbc.sql("delete from fila_espera where conta_id = :conta")
        .param("conta", conta.valor())
        .update();
    jdbc.sql("delete from cenario_jogado where conta_id = :conta")
        .param("conta", conta.valor())
        .update();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            try {
              abertura.cancelarDaContaExcluida(conta);
            } catch (RuntimeException falha) {
              LOG.warn(
                  "Falha ao encerrar encontros após exclusão da conta {} ({})",
                  conta,
                  falha.getClass().getSimpleName());
            }
          }
        });
  }
}
