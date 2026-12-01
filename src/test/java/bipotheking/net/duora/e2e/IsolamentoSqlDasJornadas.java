package bipotheking.net.duora.e2e;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.annotation.DirtiesContext.HierarchyMode;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

/**
 * Cada contexto das jornadas possui seu schema no banco efetivo do runner. Fechar a aplicação
 * elimina somente esse schema; não depende de reiniciar o Postgres nem limpa {@code public}.
 */
public final class IsolamentoSqlDasJornadas extends AbstractTestExecutionListener
    implements ContextCustomizerFactory {

  private static final String RECURSO = IsolamentoSqlDasJornadas.class.getName() + ".banco";

  @Override
  public @Nullable ContextCustomizer createContextCustomizer(
      Class<?> classe, List<ContextConfigurationAttributes> configuracoes) {
    if (!eJornada(classe)) return null;
    return new Contexto("duora_e2e_" + UUID.randomUUID().toString().replace("-", ""));
  }

  @Override
  public int getOrder() {
    // afterTestClass roda em ordem inversa: depois do DirtiesContext de ordem 3000.
    return 2500;
  }

  @Override
  public void beforeTestClass(TestContext contexto) {
    if (eJornada(contexto.getTestClass())) {
      BancoDaJornada banco =
          contexto.getApplicationContext().getBean(RECURSO, BancoDaJornada.class);
      contexto.setAttribute(RECURSO, banco);
      banco.pronto = true;
    }
  }

  @Override
  public void afterTestClass(TestContext contexto) throws SQLException {
    if (eJornada(contexto.getTestClass())) {
      BancoDaJornada banco = (BancoDaJornada) contexto.removeAttribute(RECURSO);
      // Também fecha classes novas que não tenham @DirtiesContext; nunca recarrega o contexto.
      contexto.markApplicationContextDirty(HierarchyMode.CURRENT_LEVEL);
      if (banco != null) banco.remover(true);
    }
  }

  private static boolean eJornada(Class<?> classe) {
    return classe.getPackageName().equals(IsolamentoSqlDasJornadas.class.getPackageName());
  }

  private record Contexto(String schema) implements ContextCustomizer {

    @Override
    public void customizeContext(
        ConfigurableApplicationContext contexto, MergedContextConfiguration configuracao) {
      TestPropertyValues.of(
              "spring.datasource.hikari.schema=" + schema,
              "spring.datasource.hikari.data-source-properties.currentSchema=" + schema,
              "spring.flyway.default-schema=" + schema,
              "spring.flyway.schemas=" + schema,
              "spring.flyway.create-schemas=false")
          .applyTo(contexto);

      BancoDaJornada banco = new BancoDaJornada(schema, contexto);
      RootBeanDefinition recurso = new RootBeanDefinition(BancoDaJornada.class);
      recurso.setInstanceSupplier(() -> banco);
      ((BeanDefinitionRegistry) contexto.getBeanFactory()).registerBeanDefinition(RECURSO, recurso);
      contexto.addBeanFactoryPostProcessor(fabrica -> {
        var fonte = fabrica.getBeanDefinition("dataSource");
        List<String> dependencias = new ArrayList<>();
        if (fonte.getDependsOn() != null) dependencias.addAll(Arrays.asList(fonte.getDependsOn()));
        dependencias.add(RECURSO);
        // Na destruição a ordem se inverte: pool fechado antes do DROP do schema próprio.
        fonte.setDependsOn(dependencias.toArray(String[]::new));
      });
      contexto
          .getBeanFactory()
          .addBeanPostProcessor(
              new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String nome) {
                  if ("dataSource".equals(nome)) {
                    if (!(bean instanceof HikariDataSource fonte)) {
                      throw new IllegalStateException("Fonte de dados das jornadas não é Hikari");
                    }
                    // O DataSource já foi ligado à configuração efetiva; Flyway ainda não o usou.
                    banco.criar(fonte);
                  }
                  return bean;
                }
              });
    }
  }

  private static final class BancoDaJornada implements DisposableBean {

    private final String schema;
    private final ConfigurableApplicationContext contexto;
    private @Nullable HikariDataSource fonte;
    private @Nullable Connection administracao;
    private boolean criado;
    private boolean pronto;

    private BancoDaJornada(String schema, ConfigurableApplicationContext contexto) {
      if (!schema.matches("duora_e2e_[a-f0-9]{32}")) {
        throw new IllegalArgumentException("Nome de schema não pertence à fixture");
      }
      this.schema = schema;
      this.contexto = contexto;
    }

    private void criar(HikariDataSource fonte) {
      this.fonte = fonte;
      if (!schema.equals(fonte.getSchema())) {
        throw new IllegalStateException("Pool das jornadas sem schema exclusivo");
      }
      Properties propriedades = new Properties();
      propriedades.putAll(fonte.getDataSourceProperties());
      propriedades.setProperty("currentSchema", schema);
      if (fonte.getUsername() != null) propriedades.setProperty("user", fonte.getUsername());
      if (fonte.getPassword() != null) propriedades.setProperty("password", fonte.getPassword());
      try {
        Connection conexao = DriverManager.getConnection(fonte.getJdbcUrl(), propriedades);
        administracao = conexao;
        try (var comando = conexao.createStatement()) {
          // Sem IF NOT EXISTS: uma colisão nunca autoriza tomar posse de um schema existente.
          comando.executeUpdate("create schema " + schema);
          criado = true;
          conexao.setSchema(schema);
          try (var resultado = comando.executeQuery("select current_schema()")) {
            if (!resultado.next() || !schema.equals(resultado.getString(1))) {
              throw new IllegalStateException("Conexão das jornadas caiu fora do schema próprio");
            }
          }
        }
      } catch (SQLException falha) {
        throw new IllegalStateException(
            "Não foi possível criar o schema exclusivo das jornadas", falha);
      }
    }

    @Override
    public void destroy() throws SQLException {
      // Também cobre criação parcial do pool. O bean é dependência do DataSource, não seu dono.
      if (fonte != null && !fonte.isClosed()) fonte.close();
      // Se o boot falhou, não haverá uma classe pronta para o listener finalizar.
      if (!pronto) remover(false);
    }

    private void remover(boolean exigirContextoFechado) throws SQLException {
      Connection conexao = administracao;
      administracao = null;
      if (conexao == null) return;
      try (conexao) {
        // No fluxo normal, afterTestClass roda depois de browsers e contexto totalmente fechados.
        // No boot parcial, destroy roda depois de parar Lifecycle e fechar o pool próprio.
        if (contexto.isRunning() || (exigirContextoFechado && contexto.isActive())) {
          throw new IllegalStateException("Schema próprio preservado: aplicação ainda em execução");
        }
        if (fonte != null && !fonte.isClosed()) {
          throw new IllegalStateException("Schema próprio preservado: pool ainda aberto");
        }
        if (criado) {
          try (var comando = conexao.createStatement()) {
            comando.executeUpdate("drop schema " + schema + " cascade");
            criado = false;
          }
        }
      }
    }
  }
}
