package bipotheking.net.duora.chat;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionStatus;

/**
 * Tabela {@code encontro} com volume e estatística, para conferir planos de consulta. Com uma linha
 * só, os índices empatam no custo, e a escolha muda conforme o autovacuum tenha passado ou não.
 */
final class TabelaDeEncontrosCheia {

  private TabelaDeEncontrosCheia() {}

  /**
   * Mil encontros encerrados agora, depois da data fixa dos testes: nenhum venceu a retenção. Vale
   * só na transação dada, que é desfeita no fim.
   */
  static void preparar(JdbcClient jdbc, TransactionStatus transacao) {
    transacao.setRollbackOnly();
    jdbc.sql(
            """
            insert into encontro (id, origem, cenario_id, versao, estado, aberto_em, encerrado_em)
            select gen_random_uuid(), 'PUBLICO', 'terraco', 0, '{}'::jsonb, now(), now()
            from generate_series(1, 1000)
            """)
        .update();
    jdbc.sql("analyze encontro").update();
  }
}
