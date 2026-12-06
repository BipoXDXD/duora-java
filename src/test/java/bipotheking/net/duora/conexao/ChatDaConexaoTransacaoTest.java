package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

class ChatDaConexaoTransacaoTest extends CenarioDeChatDaConexao {

  private static final long GUARDA_DO_TESTE = 6002001L;

  @Autowired private DataSource dataSource;
  @Autowired private EntityManager entityManager;
  @Autowired private PlatformTransactionManager gerente;
  @Autowired private TransactionTemplate transacao;

  @Test
  void enviosEsperamCommit() throws Exception {
    exigirTabelaDeMensagens();
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    jdbc.sql(
            """
            create function n2_pausar_primeira() returns trigger language plpgsql as $$
            begin
              if new.texto = 'primeira' then perform pg_advisory_xact_lock(6002001); end if;
              return new;
            end $$
            """)
        .update();
    jdbc.sql(
            "create trigger n2_pausar_primeira before insert on mensagem_conexao for each row execute function n2_pausar_primeira()")
        .update();
    try {
      try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
          Connection guarda = dataSource.getConnection()) {
        guarda.setAutoCommit(false);
        try (var statement = guarda.prepareStatement("select pg_advisory_xact_lock(?)")) {
          statement.setLong(1, GUARDA_DO_TESTE);
          statement.execute();
        }
        Future<JsonNode> primeira =
            executor.submit(() -> enviarERetornar(conexao, ana, "texto-ordem-0001", "primeira"));
        await()
            .atMost(Duration.ofSeconds(10))
            .untilAsserted(() ->
                assertThat(
                        jdbc.sql(
                                """
                                select exists(select 1 from pg_locks
                                  where locktype = 'advisory' and objid = 6002001 and not granted)
                                """)
                            .query(Boolean.class)
                            .single())
                    .isTrue());
        Future<JsonNode> segunda =
            executor.submit(() -> enviarERetornar(conexao, bia, "texto-ordem-0002", "segunda"));
        await()
            .atMost(Duration.ofSeconds(10))
            .untilAsserted(() ->
                assertThat(
                        jdbc.sql(
                                """
                                select count(*) from pg_locks where locktype = 'advisory' and not granted
                                """)
                            .query(Long.class)
                            .single())
                    .isGreaterThanOrEqualTo(2));

        assertThat(primeira.isDone()).isFalse();
        assertThat(segunda.isDone()).isFalse();
        assertThat(contar("mensagem_conexao")).isZero();
        assertThat(contarEventos()).isZero();
        assertThat(espia.acordadas()).isEmpty();
        guarda.commit();

        JsonNode confirmada = primeira.get(10, TimeUnit.SECONDS);
        JsonNode seguinte = segunda.get(10, TimeUnit.SECONDS);
        assertThat(seguinte.get("seq").asLong()).isGreaterThan(confirmada.get("seq").asLong());
        assertThat(contar("mensagem_conexao")).isEqualTo(2);
        assertThat(contarEventos()).isEqualTo(4);
      }
    } finally {
      jdbc.sql("drop trigger if exists n2_pausar_primeira on mensagem_conexao").update();
      jdbc.sql("drop function if exists n2_pausar_primeira()").update();
    }
  }

  @Test
  void rollbackDepoisDoFlushNaoDeixaSucesso() throws Exception {
    exigirTabelaDeMensagens();
    conferirTransacaoCompartilhada();
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());
    jdbc.sql(
            """
            create function n2_falhar_no_commit() returns trigger language plpgsql as $$
            begin raise exception 'n2 falha depois do flush'; end $$
            """)
        .update();
    jdbc.sql(
            """
            create constraint trigger n2_falhar_no_commit after insert on mensagem_conexao
            deferrable initially deferred for each row execute function n2_falhar_no_commit()
            """)
        .update();
    try {
      Exception falha =
          enviar(conexao, ana, "texto-rollback-0001", "repetivel")
              .andExpect(status().isInternalServerError())
              .andReturn()
              .getResolvedException();
      assertThat(falha).hasStackTraceContaining("n2 falha depois do flush");
      assertThat(contar("mensagem_conexao")).isZero();
      assertThat(contarEventos()).isZero();
      assertThat(
              jdbc.sql(
                      "select count(*) from chave_de_idempotencia where chave = 'texto-rollback-0001'")
                  .query(Long.class)
                  .single())
          .isZero();
      assertThat(espia.acordadas()).isEmpty();
    } finally {
      jdbc.sql("drop trigger if exists n2_falhar_no_commit on mensagem_conexao").update();
      jdbc.sql("drop function if exists n2_falhar_no_commit()").update();
    }

    enviar(conexao, ana, "texto-rollback-0001", "repetivel").andExpect(status().isCreated());
    enviar(conexao, ana, "texto-rollback-0001", "repetivel").andExpect(status().isCreated());
    assertThat(contar("mensagem_conexao")).isOne();
    assertThat(contarEventos()).isEqualTo(2);
    assertThat(
            jdbc.sql(
                    "select count(*) from chave_de_idempotencia where chave = 'texto-rollback-0001' and resposta is not null")
                .query(Long.class)
                .single())
        .isOne();
  }

  private void exigirTabelaDeMensagens() {
    assertThat(
            jdbc.sql(
                    "select exists(select 1 from pg_tables where schemaname = 'public' and tablename = 'mensagem_conexao')")
                .query(Boolean.class)
                .single())
        .as("V100 instala mensagens duráveis de conexão")
        .isTrue();
  }

  private long contarEventos() {
    return jdbc.sql("select count(*) from evento_conta where nome = 'chat.conexao.mensagem'")
        .query(Long.class)
        .single();
  }

  private void conferirTransacaoCompartilhada() {
    assertThat(gerente)
        .isInstanceOfSatisfying(
            JpaTransactionManager.class,
            jpa -> assertThat(jpa.getDataSource()).isSameAs(dataSource));
    assertThat(transacao.getTransactionManager()).isSameAs(gerente);
    transacao.executeWithoutResult(status -> {
      int pidJdbc = jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
      int pidJpa =
          entityManager
              .unwrap(Session.class)
              .doReturningWork(connection -> {
                try (var statement = connection.createStatement();
                    var resultado = statement.executeQuery("select pg_backend_pid()")) {
                  resultado.next();
                  return resultado.getInt(1);
                }
              });
      assertThat(pidJpa).isEqualTo(pidJdbc);
    });
  }
}
