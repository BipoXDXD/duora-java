package bipotheking.net.duora.eventos.infra;

import bipotheking.net.duora.eventos.dominio.RepositorioDeEventos;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Um grafo SQL independente; somente o banco é compartilhado entre nós. */
public final class NoDeEventos implements AutoCloseable {
  public final HikariDataSource pool;
  public final JdbcClient jdbc;
  public final TransactionTemplate transacao;
  public final RepositorioDeStreams streams;
  public final RepositorioDeEventos eventos;
  public final CopyOnWriteArrayList<String> comandos = new CopyOnWriteArrayList<>();

  public NoDeEventos(DataSource origem) throws SQLException {
    HikariDataSource fonte = origem.unwrap(HikariDataSource.class);
    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(fonte.getJdbcUrl());
    config.setUsername(fonte.getUsername());
    config.setPassword(fonte.getPassword());
    if (fonte.getDriverClassName() != null) {
      config.setDriverClassName(fonte.getDriverClassName());
    }
    config.setMaximumPoolSize(2);
    config.setMinimumIdle(0);
    config.setConnectionTimeout(500);
    config.addDataSourceProperty("logServerErrorDetail", "false");
    pool = new HikariDataSource(config);
    DataSource observado =
        new AbstractDataSource() {
          @Override
          public Connection getConnection() throws SQLException {
            return observar(pool.getConnection());
          }

          @Override
          public Connection getConnection(String usuario, String senha) throws SQLException {
            return observar(pool.getConnection(usuario, senha));
          }
        };
    jdbc = JdbcClient.create(observado);
    JdbcTransactionManager gerenciador = new JdbcTransactionManager(observado);
    transacao = new TransactionTemplate(gerenciador);
    JsonMapper json = JsonMapper.builder().build();
    streams = new StreamsJdbc(jdbc, gerenciador, json);
    eventos = new EventosJdbc(jdbc, json, gerenciador);
  }

  private Connection observar(Connection original) {
    return (Connection)
        Proxy.newProxyInstance(
            Connection.class.getClassLoader(),
            new Class<?>[] {Connection.class},
            (proxy, metodo, argumentos) -> {
              if (metodo.getName().equals("prepareStatement")
                  && argumentos[0] instanceof String sql) {
                comandos.add(sql);
              }
              try {
                return metodo.invoke(original, argumentos);
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            });
  }

  @Override
  public void close() {
    pool.close();
  }
}
