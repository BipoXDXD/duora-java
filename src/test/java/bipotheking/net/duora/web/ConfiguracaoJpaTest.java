package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/** Confere as travas da ADR 0012 para JPA/Hibernate em produção e nos testes. */
class ConfiguracaoJpaTest {

  @Test
  void configuracaoPrincipalMantemOsivDesligadoEDdlEmValidate() throws IOException {
    Properties principal = carregar("/application.properties");

    assertThat(principal.getProperty("spring.jpa.open-in-view")).isEqualTo("false");
    assertThat(principal.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
  }

  @Test
  void configuracaoDeTesteMantemOsivDesligadoEDdlEmValidate() throws IOException {
    Properties teste = carregar("/config/application.properties");

    assertThat(teste.getProperty("spring.jpa.open-in-view")).isEqualTo("false");
    assertThat(teste.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
  }

  private static Properties carregar(String caminho) throws IOException {
    try (InputStream entrada = ConfiguracaoJpaTest.class.getResourceAsStream(caminho)) {
      assertThat(entrada).as("%s no classpath", caminho).isNotNull();
      Properties propriedades = new Properties();
      propriedades.load(entrada);
      return propriedades;
    }
  }
}
