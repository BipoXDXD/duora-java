package bipotheking.net.duora.web;

import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Abre o DataSource efetivo dos testes (TC {@code jdbc:tc:} local ou {@code SPRING_DATASOURCE_*}
 * sem Docker no CI macOS) e cria/descarta esquemas isolados.
 */
public final class BancoDeInstanciasDeTeste implements AutoCloseable {
  private final ConfigurableApplicationContext contexto;
  private final String url;
  private final @Nullable String usuario;
  private final @Nullable String senha;
  private final @Nullable String driver;
  private final JdbcClient jdbc;

  private BancoDeInstanciasDeTeste() {
    this.contexto =
        new SpringApplicationBuilder(Banco.class)
            .web(WebApplicationType.NONE)
            .registerShutdownHook(false)
            .properties(
                Map.of(
                    "spring.main.banner-mode",
                    "off",
                    "spring.docker.compose.enabled",
                    false,
                    "spring.datasource.hikari.maximum-pool-size",
                    1,
                    "spring.datasource.hikari.minimum-idle",
                    0))
            .run();
    HikariDataSource origem = contexto.getBean(HikariDataSource.class);
    this.url = Objects.requireNonNull(origem.getJdbcUrl());
    this.usuario = origem.getUsername();
    this.senha = origem.getPassword();
    this.driver = origem.getDriverClassName();
    this.jdbc = JdbcClient.create(origem);
  }

  public static BancoDeInstanciasDeTeste iniciar() {
    return new BancoDeInstanciasDeTeste();
  }

  public String url() {
    return url;
  }

  public @Nullable String usuario() {
    return usuario;
  }

  public @Nullable String senha() {
    return senha;
  }

  public @Nullable String driver() {
    return driver;
  }

  public String criarEsquema(String prefixo) {
    if (!prefixo.matches("[a-z0-9_]+")) {
      throw new IllegalArgumentException("Prefixo inválido: " + prefixo);
    }
    String esquema = prefixo + "_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("create schema " + esquema).update();
    return esquema;
  }

  public void removerEsquema(String esquema) {
    if (!esquema.matches("[a-z0-9_]+")) {
      throw new IllegalArgumentException("Esquema inválido: " + esquema);
    }
    jdbc.sql("drop schema if exists " + esquema + " cascade").update();
  }

  @Override
  public void close() {
    contexto.close();
  }

  @TestConfiguration(proxyBeanMethods = false)
  @Import(DataSourceAutoConfiguration.class)
  static class Banco {}
}
