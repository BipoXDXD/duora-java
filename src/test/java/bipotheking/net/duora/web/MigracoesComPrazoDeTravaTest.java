package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicReference;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class MigracoesComPrazoDeTravaTest extends BancoDeTeste {
  @Autowired private Flyway flyway;
  @Autowired private HikariDataSource banco;

  @Test
  void limiteSoValeNaMigracaoEPoolVoltaAoPadraoDepoisDoCommit() throws Exception {
    AtomicReference<String> durante = new AtomicReference<>();
    try (HikariDataSource pool = poolDeMigracao()) {
      try {
        migracao(pool, "teste_timeout_commit", new V1__VerificaPrazo(durante, null)).migrate();

        assertThat(durante.get()).isEqualTo("5s");
        assertPoolSemPrazoDeTrava(pool);
      } finally {
        jdbc.sql("drop schema if exists teste_timeout_commit cascade").update();
      }
    }
  }

  @Test
  void travaInterrompeMigracaoERollbackRestauraTodasAsConexoesDoPool() throws Exception {
    AtomicReference<String> durante = new AtomicReference<>();
    AtomicReference<String> motivo = new AtomicReference<>();
    try (HikariDataSource pool = poolDeMigracao();
        Connection bloqueador = banco.getConnection()) {
      bloqueador.setAutoCommit(false);
      try {
        try (var comando = bloqueador.createStatement()) {
          comando.execute("lock table public.conta in access exclusive mode");
        }
        Flyway migracao =
            migracao(pool, "teste_timeout_rollback", new V1__VerificaPrazo(durante, motivo));

        assertThatThrownBy(migracao::migrate).isInstanceOf(FlywayException.class);

        assertThat(motivo.get()).isEqualTo("55P03");
        assertThat(durante.get()).isEqualTo("5s");
        assertPoolSemPrazoDeTrava(pool);
      } finally {
        bloqueador.rollback();
        jdbc.sql("drop schema if exists teste_timeout_rollback cascade").update();
      }
    }
  }

  private Flyway migracao(HikariDataSource pool, String schema, BaseJavaMigration migracao) {
    return Flyway.configure()
        .configuration(flyway.getConfiguration())
        .dataSource(pool)
        .defaultSchema(schema)
        .schemas(schema)
        .locations(new String[0])
        .javaMigrations(migracao)
        .load();
  }

  private HikariDataSource poolDeMigracao() {
    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(banco.getJdbcUrl());
    config.setUsername(banco.getUsername());
    config.setPassword(banco.getPassword());
    config.setMaximumPoolSize(2);
    config.setMinimumIdle(0);
    return new HikariDataSource(config);
  }

  private static void assertPoolSemPrazoDeTrava(HikariDataSource pool) throws SQLException {
    // Segura as duas ao mesmo tempo para conferir também a conexão que executou o DDL.
    try (Connection primeira = pool.getConnection();
        Connection segunda = pool.getConnection()) {
      for (Connection conexao : new Connection[] {primeira, segunda}) {
        try (var comando = conexao.createStatement();
            var resultado = comando.executeQuery("show lock_timeout")) {
          assertThat(resultado.next()).isTrue();
          assertThat(resultado.getString(1)).isEqualTo("0");
        }
      }
    }
  }

  private static class V1__VerificaPrazo extends BaseJavaMigration {
    private final AtomicReference<String> durante;
    private final AtomicReference<String> motivo;

    V1__VerificaPrazo(AtomicReference<String> durante, AtomicReference<String> motivo) {
      this.durante = durante;
      this.motivo = motivo;
    }

    @Override
    public void migrate(Context contexto) throws SQLException {
      try (var comando = contexto.getConnection().createStatement()) {
        try (var resultado = comando.executeQuery("show lock_timeout")) {
          resultado.next();
          durante.set(resultado.getString(1));
        }
        if (motivo != null) {
          comando.execute("set local statement_timeout = '7s'");
          try {
            comando.execute("lock table public.conta in share row exclusive mode");
          } catch (SQLException falha) {
            motivo.set(falha.getSQLState());
            throw falha;
          }
        }
      }
    }
  }
}
