package bipotheking.net.duora.conexao;

import bipotheking.net.duora.DuoraApplication;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Entrypoint somente de testes. Os argumentos contêm caminhos, nunca credenciais. */
public final class NoDeConexao {
  private NoDeConexao() {}

  public static void main(String[] argumentos) throws Exception {
    Properties valores = ArquivosDeConexao.ler(Path.of(argumentos[0]));
    Map<String, Object> propriedades = new HashMap<>();
    valores.forEach((chave, valor) -> propriedades.put(chave.toString(), valor));
    boolean comAvisos = Boolean.parseBoolean(valores.getProperty("fixture.avisos", "false"));
    var builder = new SpringApplicationBuilder(Aplicacao.class);
    if (comAvisos)
      builder.sources(bipotheking.net.duora.conexao.infra.ConfiguracaoDeAvisosEntreJvms.class);
    var contexto =
        builder
            .web(WebApplicationType.SERVLET)
            .initializers(app ->
                app.getEnvironment()
                    .getPropertySources()
                    .addFirst(new MapPropertySource("fixture-duas-jvms", propriedades)))
            .run();
    try {
      if (Boolean.parseBoolean(valores.getProperty("fixture.seed", "false"))) {
        Properties seed = new Properties();
        for (int i = 0; i < 8; i++) {
          var cenario = contexto.getBean(ConexoesDeTeste.class).criar();
          String prefixo = "c" + i + ".";
          seed.setProperty(prefixo + "conexao", cenario.conexao().toString());
          seed.setProperty(prefixo + "outraConexao", cenario.outraConexao().toString());
          guardar(seed, prefixo + "ana.", cenario.ana());
          guardar(seed, prefixo + "bia.", cenario.bia());
          guardar(seed, prefixo + "terceira.", cenario.terceira());
        }
        ArquivosDeConexao.gravar(Path.of(valores.getProperty("fixture.seed-arquivo")), seed);
      }
      JdbcClient jdbc = contexto.getBean(JdbcClient.class);
      Properties pronto = new Properties();
      pronto.setProperty("pid", Long.toString(ProcessHandle.current().pid()));
      pronto.setProperty(
          "porta",
          Integer.toString(((WebServerApplicationContext) contexto).getWebServer().getPort()));
      pronto.setProperty(
          "esquema", jdbc.sql("select current_schema()").query(String.class).single());
      pronto.setProperty(
          "postgres", jdbc.sql("show server_version_num").query(String.class).single());
      Path caminhoPronto = Path.of(valores.getProperty("fixture.pronto"));
      if (comAvisos) ControleDeAvisosDeTeste.iniciar(contexto, caminhoPronto.getParent());
      ArquivosDeConexao.gravar(caminhoPronto, pronto);
    } catch (Exception | Error falha) {
      contexto.close();
      throw falha;
    }
  }

  private static void guardar(Properties seed, String prefixo, ContaDeTeste conta) {
    seed.setProperty(prefixo + "id", conta.id().valor().toString());
    seed.setProperty(prefixo + "cookie", conta.cookie());
  }

  @TestConfiguration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @ComponentScan(
      basePackageClasses = DuoraApplication.class,
      excludeFilters = {
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = DuoraApplication.class),
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = ForaDaProducao.class)
      })
  @Import(ConexoesDeTeste.class)
  static class Aplicacao {}

  public static final class ForaDaProducao implements TypeFilter {
    private static final String ORIGEM =
        DuoraApplication.class.getProtectionDomain().getCodeSource().getLocation().toExternalForm();

    @Override
    public boolean match(MetadataReader leitor, MetadataReaderFactory fabrica) throws IOException {
      return !leitor.getResource().getURL().toExternalForm().startsWith(ORIGEM);
    }
  }
}
