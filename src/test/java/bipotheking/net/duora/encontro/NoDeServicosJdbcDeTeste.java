package bipotheking.net.duora.encontro;

import bipotheking.net.duora.eventos.EntregaDeEventos;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.HistoricoDeCenarios;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.random.RandomGenerator;
import javax.sql.DataSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Grafo Spring produtivo separado, sem HTTP/agendadores e sem estado de negócio comum à outra JVM.
 */
final class NoDeServicosJdbcDeTeste implements AutoCloseable {
  private final ConfigurableApplicationContext contexto;
  private final HikariDataSource pool;
  private final EntregaEspia entrega = new EntregaEspia();

  NoDeServicosJdbcDeTeste(HikariDataSource origem, Clock relogio) {
    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(origem.getJdbcUrl());
    config.setUsername(origem.getUsername());
    config.setPassword(origem.getPassword());
    config.setDriverClassName(origem.getDriverClassName());
    config.setMaximumPoolSize(4);
    config.setMinimumIdle(0);
    config.addDataSourceProperty("logServerErrorDetail", false);
    pool = new HikariDataSource(config);
    try {
      contexto =
          new SpringApplicationBuilder(Grafo.class)
              .web(WebApplicationType.NONE)
              .registerShutdownHook(false)
              .properties(
                  "spring.main.banner-mode=off",
                  "duora.agendamentos.habilitados=false",
                  "duora.push.habilitado=false")
              .initializers(application -> {
                GenericApplicationContext graph = (GenericApplicationContext) application;
                graph.registerBean("dataSource", DataSource.class, () -> pool);
                graph.registerBean(
                    "clockDoGrafo",
                    Clock.class,
                    () -> relogio,
                    definition -> definition.setPrimary(true));
                graph.registerBean(
                    "tempoDasSalasDoGrafo",
                    TempoDasSalas.class,
                    () -> relogio::instant,
                    definition -> definition.setPrimary(true));
                graph.registerBean(
                    "entregaDoGrafo",
                    EntregaDeEventos.class,
                    () -> entrega,
                    definition -> definition.setPrimary(true));
              })
              .run();
    } catch (RuntimeException | Error falha) {
      pool.close();
      throw falha;
    }
  }

  <T> T servico(Class<T> tipo) {
    return contexto.getBean(tipo);
  }

  Encontros salas() {
    return servico(Encontros.class);
  }

  JdbcClient jdbc() {
    return servico(JdbcClient.class);
  }

  TransactionTemplate transacao() {
    return servico(TransactionTemplate.class);
  }

  RepositorioDeSalas repositorio() {
    return servico(RepositorioDeSalas.class);
  }

  RepositorioDeEncontros encontrosRepo() {
    return servico(RepositorioDeEncontros.class);
  }

  EntregaEspia entrega() {
    return entrega;
  }

  @Override
  public void close() {
    try {
      contexto.close();
    } finally {
      pool.close();
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @ConfigurationPropertiesScan("bipotheking.net.duora")
  @ComponentScan(
      basePackages = "bipotheking.net.duora",
      excludeFilters = @ComponentScan.Filter(type = FilterType.CUSTOM, classes = SoProducao.class))
  static class Grafo {
    @Bean
    RandomGenerator aleatorio() {
      return new SecureRandom();
    }

    @Bean
    GeradorDeIds geradorDeIds(Clock relogio, RandomGenerator aleatorio) {
      return new GeradorDeIds(relogio, aleatorio);
    }

    /**
     * Espias preservam os colaboradores SQL; os testes inserem apenas barreiras/falha deliberada.
     */
    @Bean
    static BeanPostProcessor pontosDeControle() {
      return new BeanPostProcessor() {
        @Override
        public Object postProcessAfterInitialization(Object bean, String nome) {
          if (bean instanceof RepositorioDeSalas
              || bean instanceof HistoricoDeCenarios
              || bean instanceof Perfis) {
            return Mockito.spy(bean);
          }
          return bean;
        }
      };
    }
  }

  static final class SoProducao implements TypeFilter {
    @Override
    public boolean match(MetadataReader metadata, MetadataReaderFactory factory)
        throws IOException {
      String tipo = metadata.getClassMetadata().getClassName();
      return tipo.equals("bipotheking.net.duora.DuoraApplication")
          || tipo.equals("bipotheking.net.duora.web.BaseConfig")
          || metadata.getResource().getURL().toExternalForm().contains("/test-classes/");
    }
  }
}
