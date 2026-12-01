package bipotheking.net.duora.e2e;

import bipotheking.net.duora.DuoraApplication;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Objects;
import org.assertj.core.api.SoftAssertions;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestContextManager;
import org.springframework.transaction.PlatformTransactionManager;

/** O isolamento SQL da infraestrutura das jornadas, com dois servidores reais e sem browser. */
class IsolamentoSqlDasJornadasTest {

  @Test
  void contextosIsolamContasEFecharUmRemoveSomenteSeuSchema() throws Exception {
    try (NoDoTeste a = new NoDoTeste(new NoA());
        NoDoTeste b = new NoDoTeste(new NoB())) {
      a.iniciar();
      b.iniciar();
      ConfigurableApplicationContext contextoA = a.contexto();
      ConfigurableApplicationContext contextoB = b.contexto();
      HikariDataSource poolA = contextoA.getBean(HikariDataSource.class);
      HikariDataSource poolB = contextoB.getBean(HikariDataSource.class);
      JdbcClient jdbcA = contextoA.getBean(JdbcClient.class);
      JdbcClient jdbcB = contextoB.getBean(JdbcClient.class);
      String schemaA = schema(jdbcA);
      String schemaB = schema(jdbcB);
      ContaId contaA = contextoA.getBean(ContasDeTeste.class).criarAtiva().id();

      SoftAssertions.assertSoftly(soft -> {
        soft.assertThat(contextoA).isNotSameAs(contextoB);
        soft.assertThat(poolA).isNotSameAs(poolB);
        soft.assertThat(jdbcA).isNotSameAs(jdbcB);
        soft.assertThat(contextoA.getBean(PlatformTransactionManager.class))
            .isNotSameAs(contextoB.getBean(PlatformTransactionManager.class));
        soft.assertThat(((WebServerApplicationContext) contextoA).getWebServer().getPort())
            .isNotEqualTo(((WebServerApplicationContext) contextoB).getWebServer().getPort());
        soft.assertThat(jdbcA.sql("select pg_backend_pid()").query(Integer.class).single())
            .isNotEqualTo(jdbcB.sql("select pg_backend_pid()").query(Integer.class).single());
        soft.assertThat(jdbcA.sql("select current_database()").query(String.class).single())
            .isEqualTo(jdbcB.sql("select current_database()").query(String.class).single());
        soft.assertThat(schemaA).as("schema próprio de A").isNotEqualTo("public");
        soft.assertThat(schemaB).as("schema próprio de B").isNotEqualTo("public");
        soft.assertThat(schemaA).as("schemas independentes").isNotEqualTo(schemaB);
        soft.assertThat(caminho(jdbcA)).as("A sem fallback public").isEqualTo("{" + schemaA + "}");
        soft.assertThat(caminho(jdbcB)).as("B sem fallback public").isEqualTo("{" + schemaB + "}");
        soft.assertThat(contas(jdbcA, contaA)).as("conta A existe em A").isEqualTo(1);
        soft.assertThat(contas(jdbcB, contaA)).as("B não enxerga a conta A").isZero();
        soft.assertThat(schemas(jdbcB, schemaA))
            .as("B observa o schema A antes do teardown")
            .isEqualTo(1);

        ContaId contaB = contextoB.getBean(ContasDeTeste.class).criarAtiva().id();
        soft.assertThat(contas(jdbcB, contaB)).as("conta B existe antes de fechar A").isEqualTo(1);
        a.encerrarPeloCicloDeTeste();

        soft.assertThat(contextoA.isActive()).as("afterTestClass fecha A").isFalse();
        soft.assertThat(poolA.isClosed()).as("pool A fechado antes do descarte").isTrue();
        soft.assertThat(contextoB.isActive()).as("B continua ativo").isTrue();
        soft.assertThat(poolB.isClosed()).as("pool B preservado").isFalse();
        soft.assertThat(schemas(jdbcB, schemaA))
            .as("schema A removido pelo teardown da fixture")
            .isZero();
        soft.assertThat(schema(jdbcB)).as("schema B preservado").isEqualTo(schemaB);
        soft.assertThat(contas(jdbcB, contaB)).as("conta B preservada após fechar A").isEqualTo(1);
      });
    }
  }

  private static String schema(JdbcClient jdbc) {
    return jdbc.sql("select current_schema()").query(String.class).single();
  }

  private static String caminho(JdbcClient jdbc) {
    return jdbc.sql("select current_schemas(false)::text").query(String.class).single();
  }

  private static long contas(JdbcClient jdbc, ContaId conta) {
    return jdbc.sql("select count(*) from conta where id = :conta")
        .param("conta", conta.valor())
        .query(Long.class)
        .single();
  }

  private static long schemas(JdbcClient jdbc, String nome) {
    return jdbc.sql("select count(*) from pg_namespace where nspname = :schema")
        .param("schema", nome)
        .query(Long.class)
        .single();
  }

  @DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
  @SpringBootTest(
      classes = DuoraApplication.class,
      webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
      properties = "spring.application.name=jornada-isolamento-a")
  static class NoA {}

  @DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
  @SpringBootTest(
      classes = DuoraApplication.class,
      webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
      properties = "spring.application.name=jornada-isolamento-b")
  static class NoB {}

  /** Os recursos existem antes do bootstrap, para também fechar uma inicialização parcial. */
  private static final class NoDoTeste implements AutoCloseable {

    private final Object instancia;
    private final TestContextManager gerenciador;
    private @Nullable ConfigurableApplicationContext contexto;
    private boolean inicioTentado;
    private boolean encerramentoTentado;

    NoDoTeste(Object instancia) {
      this.instancia = instancia;
      gerenciador = new TestContextManager(instancia.getClass());
    }

    void iniciar() throws Exception {
      inicioTentado = true;
      gerenciador.beforeTestClass();
      contexto =
          (ConfigurableApplicationContext) gerenciador.getTestContext().getApplicationContext();
      gerenciador.prepareTestInstance(instancia);
    }

    ConfigurableApplicationContext contexto() {
      return Objects.requireNonNull(contexto);
    }

    void encerrarPeloCicloDeTeste() {
      if (!inicioTentado || encerramentoTentado) return;
      encerramentoTentado = true;
      try {
        gerenciador.afterTestClass();
      } catch (Exception falha) {
        throw new IllegalStateException("Falha no encerramento do contexto de teste", falha);
      }
    }

    @Override
    public void close() {
      Throwable falha = null;
      try {
        encerrarPeloCicloDeTeste();
      } catch (RuntimeException | Error encerramento) {
        falha = encerramento;
      }
      // A assertion observa afterTestClass sozinho; este fallback só roda no finally do recurso.
      try {
        if (contexto != null && contexto.isActive()) contexto.close();
      } catch (RuntimeException | Error fechamento) {
        if (falha == null) falha = fechamento;
        else falha.addSuppressed(fechamento);
      }
      if (falha instanceof Error erro) throw erro;
      if (falha instanceof RuntimeException erro) throw erro;
    }
  }
}
