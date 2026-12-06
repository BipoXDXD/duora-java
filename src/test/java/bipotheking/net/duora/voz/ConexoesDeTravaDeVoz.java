package bipotheking.net.duora.voz;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Properties;
import javax.sql.DataSource;

/**
 * Abre conexões físicas dedicadas para travas/portões de testes de concorrência de voz, sem ocupar
 * vagas do {@link HikariDataSource} compartilhado da aplicação.
 */
final class ConexoesDeTravaDeVoz {

  private ConexoesDeTravaDeVoz() {}

  static Connection abrirComWatchdog(DataSource dataSource) throws Exception {
    Connection conn;
    if (dataSource instanceof HikariDataSource hikari) {
      String urlFisica;
      String usuarioFisico;
      try (Connection amostra = hikari.getConnection()) {
        var meta = amostra.getMetaData();
        urlFisica = meta.getURL();
        usuarioFisico = meta.getUserName();
      }
      String jdbcUrl = hikari.getJdbcUrl();
      String senhaFisica =
          (jdbcUrl != null && jdbcUrl.startsWith("jdbc:tc:postgresql:"))
              ? "test"
              : hikari.getPassword();
      Properties props = new Properties();
      if (usuarioFisico != null) {
        props.setProperty("user", usuarioFisico);
      }
      if (senhaFisica != null) {
        props.setProperty("password", senhaFisica);
      }
      conn = DriverManager.getConnection(urlFisica, props);
    } else {
      conn = dataSource.getConnection();
    }
    try {
      conn.setAutoCommit(false);
      try (var st = conn.createStatement()) {
        st.execute("set local lock_timeout = '5s'");
        st.execute("set local statement_timeout = '12s'");
      }
      return conn;
    } catch (Throwable falha) {
      try {
        conn.close();
      } catch (Throwable suprimida) {
        falha.addSuppressed(suprimida);
      }
      throw falha;
    }
  }
}
