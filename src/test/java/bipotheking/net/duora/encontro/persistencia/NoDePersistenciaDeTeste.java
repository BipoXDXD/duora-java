package bipotheking.net.duora.encontro.persistencia;

import bipotheking.net.duora.encontro.RepositorioDeEncontros;
import bipotheking.net.duora.encontro.RepositorioDeSalas;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.web.BancoDeInstanciasDeTeste;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Um pool e um grafo de persistência reais por nó; nenhum servidor, scheduler ou cache comum. */
final class NoDePersistenciaDeTeste implements AutoCloseable {
  private final HikariDataSource pool;
  private final AnnotationConfigApplicationContext contexto;
  private final JdbcClient jdbc;
  private final TransactionTemplate transacao;
  private final RetratoJson codec;
  private final RepositorioDeEncontros encontros;

  NoDePersistenciaDeTeste(BancoDeInstanciasDeTeste banco, String esquema) {
    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(banco.url());
    if (banco.usuario() != null) config.setUsername(banco.usuario());
    if (banco.senha() != null) config.setPassword(banco.senha());
    if (banco.driver() != null) config.setDriverClassName(banco.driver());
    config.setSchema(esquema);
    config.setMaximumPoolSize(3);
    config.setMinimumIdle(0);
    config.setConnectionTimeout(5000);
    pool = new HikariDataSource(config);
    try {
      contexto = new AnnotationConfigApplicationContext();
    } catch (RuntimeException | Error falha) {
      FechamentoDeRecursos.aposFalha(falha, pool::close);
      throw falha;
    }
    try {
      jdbc = JdbcClient.create(pool);
      transacao = new TransactionTemplate(new JdbcTransactionManager(pool));
      JsonMapper json = JsonMapper.builder().build();
      CatalogoDeCenarios catalogo = new CatalogoDeCenarios(List.of(Terraco.CENARIO));
      codec = new RetratoJson(json, catalogo);
      encontros = new RepositorioDeEncontrosJdbc(jdbc, codec);
      contexto.registerBean(DataSource.class, () -> pool);
      contexto.registerBean(JdbcClient.class, () -> jdbc);
      contexto.registerBean(JsonMapper.class, () -> json);
      contexto.registerBean(CatalogoDeCenarios.class, () -> catalogo);
      // Somente o adapter V1 existente, usado para a prova de independência e a guarda aprovada.
      contexto.scan("bipotheking.net.duora.encontro.infra");
      contexto.refresh();
      if (!esquema.equals(jdbc.sql("select current_schema()").query(String.class).single())) {
        throw new IllegalStateException("O pool não aponta para o esquema exclusivo da prova.");
      }
    } catch (RuntimeException | Error falha) {
      FechamentoDeRecursos.aposFalha(falha, contexto::close, pool::close);
      throw falha;
    }
  }

  HikariDataSource pool() {
    return pool;
  }

  JdbcClient jdbc() {
    return jdbc;
  }

  TransactionTemplate transacao() {
    return transacao;
  }

  RetratoJson codec() {
    return codec;
  }

  RepositorioDeEncontros encontros() {
    return encontros;
  }

  RepositorioDeSalas legado() {
    return contexto.getBean(RepositorioDeSalas.class);
  }

  @Override
  public void close() {
    FechamentoDeRecursos.fechar(contexto::close, pool::close);
  }
}
