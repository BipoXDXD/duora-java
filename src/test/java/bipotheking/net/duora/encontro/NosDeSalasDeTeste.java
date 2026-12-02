package bipotheking.net.duora.encontro;

import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.security.SecureRandom;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Dois grafos independentes; somente PostgreSQL, catálogo imutável e relógio são comuns. */
final class NosDeSalasDeTeste implements AutoCloseable {

  private final AnnotationConfigApplicationContext contexto;
  private final HikariDataSource pool;

  NosDeSalasDeTeste(
      HikariDataSource origem,
      Clock relogio,
      LimitesSala limites,
      CatalogoDeCenarios catalogo,
      JsonMapper json) {
    this(origem, relogio, limites, catalogo, json, false);
  }

  NosDeSalasDeTeste(
      HikariDataSource origem,
      Clock relogio,
      LimitesSala limites,
      CatalogoDeCenarios catalogo,
      JsonMapper json,
      boolean tempoSql) {
    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(origem.getJdbcUrl());
    config.setUsername(origem.getUsername());
    config.setPassword(origem.getPassword());
    config.setDriverClassName(origem.getDriverClassName());
    config.setMaximumPoolSize(3);
    config.setMinimumIdle(0);
    pool = new HikariDataSource(config);
    contexto = new AnnotationConfigApplicationContext();
    contexto.registerBean(DataSource.class, () -> pool);
    contexto.registerBean(Clock.class, () -> relogio);
    contexto.registerBean(LimitesSala.class, () -> limites);
    contexto.registerBean(LimitesDoEncontro.class, () -> LimitesDoEncontro.PADRAO);
    contexto.registerBean(CatalogoDeCenarios.class, () -> catalogo);
    contexto.registerBean(JsonMapper.class, () -> json);
    contexto.registerBean(JdbcClient.class, () -> JdbcClient.create(pool));
    contexto.registerBean(GeradorDeIds.class, () -> new GeradorDeIds(relogio, new SecureRandom()));
    contexto.registerBean(
        TransactionTemplate.class, () -> new TransactionTemplate(new JdbcTransactionManager(pool)));
    contexto.registerBean(
        TempoDasSalas.class,
        () ->
            tempoSql ? () -> contexto.getBean(RepositorioDeSalas.class).agora() : relogio::instant);
    contexto.register(Encontros.class);
    contexto.scan(
        "bipotheking.net.duora.encontro.infra", "bipotheking.net.duora.encontro.persistencia");
    contexto.refresh();
  }

  Encontros salas() {
    return contexto.getBean(Encontros.class);
  }

  TransactionTemplate transacao() {
    return contexto.getBean(TransactionTemplate.class);
  }

  JdbcClient jdbc() {
    return contexto.getBean(JdbcClient.class);
  }

  @Override
  public void close() {
    contexto.close();
    pool.close();
  }
}
