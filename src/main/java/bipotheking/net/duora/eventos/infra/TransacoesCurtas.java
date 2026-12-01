package bipotheking.net.duora.eventos.infra;

import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Orçamento próprio só quando não há transação de negócio do chamador. */
final class TransacoesCurtas {
  private final JdbcClient jdbc;
  private final TransactionTemplate transacao;

  TransacoesCurtas(JdbcClient jdbc, PlatformTransactionManager gerenciador) {
    this.jdbc = jdbc;
    transacao = new TransactionTemplate(gerenciador);
  }

  <T> T executar(Supplier<T> operacao) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      return operacao.get();
    }
    return transacao.execute(status -> {
      jdbc.sql(
              "select set_config('statement_timeout', '400ms', true), "
                  + "set_config('lock_timeout', '400ms', true)")
          .query((rs, linha) -> Boolean.TRUE)
          .single();
      return operacao.get();
    });
  }

  void executar(Runnable operacao) {
    executar(() -> {
      operacao.run();
      return Boolean.TRUE;
    });
  }
}
