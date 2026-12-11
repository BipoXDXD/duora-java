package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.nucleo.Origem;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Properties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.web.server.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.PropertiesPropertySource;

/**
 * Tomcat de verdade com as chaves {@code server.*} e {@code duora.origem.*} de {@code
 * application-prod.properties}, sem banco: o teste faz o papel do Traefik, que chega ao app por um
 * IP privado.
 */
class AtrasDoProxyEmProdTest {

  private static final String IP_DA_BORDA = "172.68.10.20";

  private static AnnotationConfigServletWebServerApplicationContext contexto;
  private static HttpClient cliente;

  @BeforeAll
  static void subir() throws IOException {
    Properties servidor = chavesDoServidorEmProd();
    servidor.setProperty("server.address", "127.0.0.1");
    servidor.setProperty("server.port", "0");
    contexto = new AnnotationConfigServletWebServerApplicationContext();
    contexto
        .getEnvironment()
        .getPropertySources()
        .addFirst(new PropertiesPropertySource("servidor-de-prod", servidor));
    contexto.register(ServidorMinimo.class);
    contexto.refresh();
    cliente = HttpClient.newHttpClient();
  }

  @AfterAll
  static void descer() {
    cliente.close();
    contexto.close();
  }

  @ParameterizedTest
  @ValueSource(strings = {"203.0.113.7", "2001:db8:0:0:0:0:0:7"})
  void origemEhOVisitanteInformadoPeloCloudflare(String visitante) throws Exception {
    HttpResponse<String> resposta =
        pedir("X-Forwarded-For", IP_DA_BORDA, "CF-Connecting-IP", visitante);

    assertThat(resposta.body()).startsWith(visitante + " ");
  }

  @Test
  void portaEhADoVisitanteInformadaPeloCloudflare() throws Exception {
    HttpResponse<String> resposta =
        pedir("CF-Connecting-IP", "203.0.113.7", "X-Visitor-Port", "40000");

    assertThat(resposta.body()).isEqualTo("203.0.113.7 40000");
  }

  @Test
  void semOCabecalhoDoCloudflareValeAConexaoDireta() throws Exception {
    HttpResponse<String> resposta = pedir("X-Forwarded-For", "198.51.100.9");

    assertThat(resposta.body()).startsWith("127.0.0.1 ");
  }

  @Test
  void httpsTerminadoNoProxyLigaOHsts() throws Exception {
    HttpResponse<String> resposta = pedir("X-Forwarded-Proto", "https");

    assertThat(resposta.headers().firstValue("Strict-Transport-Security"))
        .hasValue("max-age=31536000");
  }

  private static HttpResponse<String> pedir(String... cabecalhos) throws Exception {
    URI endereco = URI.create("http://127.0.0.1:" + contexto.getWebServer().getPort() + "/");
    return cliente.send(
        HttpRequest.newBuilder(endereco).headers(cabecalhos).build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private static Properties chavesDoServidorEmProd() throws IOException {
    Properties prod = new Properties();
    try (InputStream entrada =
        AtrasDoProxyEmProdTest.class.getResourceAsStream("/application-prod.properties")) {
      assertThat(entrada).as("application-prod.properties no classpath").isNotNull();
      prod.load(entrada);
    }
    prod.keySet()
        .removeIf(chave ->
            !String.valueOf(chave).startsWith("server.")
                && !String.valueOf(chave).startsWith("duora.origem."));
    return prod;
  }

  @Configuration(proxyBeanMethods = false)
  @ImportAutoConfiguration({
    PropertyPlaceholderAutoConfiguration.class,
    TomcatServletWebServerAutoConfiguration.class
  })
  @Import({CabecalhosDeSeguranca.class, OrigemDaRequisicao.class})
  static class ServidorMinimo {

    @Bean
    ServletRegistrationBean<HttpServlet> origemLida(OrigemDaRequisicao origem) {
      return new ServletRegistrationBean<>(new OrigemLida(origem), "/");
    }
  }

  /** Responde com o IP e a porta que os limites de taxa e o registro de acesso usariam. */
  private static final class OrigemLida extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private final transient OrigemDaRequisicao origem;

    OrigemLida(OrigemDaRequisicao origem) {
      this.origem = origem;
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      Origem lida = origem.de(request);
      response.getWriter().print(lida.ip() + " " + lida.porta());
    }
  }
}
