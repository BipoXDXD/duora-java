package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class RotasAdminTest extends BancoDeTeste {

  private static final Pattern VARIAVEL = Pattern.compile("\\{([^}]+)}");

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping mappings;

  @Autowired private ContasDeTeste contas;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void todaRotaAdminRecusaQuemNaoEAdmin() throws Exception {
    ContaDeTeste comum = contas.criar("Comum", LocalDate.of(1992, 3, 4));
    List<String> rotasVerificadas = new ArrayList<>();

    for (Map.Entry<RequestMappingInfo, HandlerMethod> entrada :
        mappings.getHandlerMethods().entrySet()) {
      RequestMappingInfo info = entrada.getKey();
      Set<String> padroes = info.getPatternValues();
      for (String padrao : padroes) {
        if (!padrao.startsWith("/api/admin")) {
          continue;
        }
        String caminho = preencherVariaveis(padrao);
        Set<RequestMethod> metodos = info.getMethodsCondition().getMethods();
        List<RequestMethod> listaMetodos =
            metodos.isEmpty() ? List.of(RequestMethod.GET) : List.copyOf(metodos);
        for (RequestMethod metodo : listaMetodos) {
          HttpMethod http = HttpMethod.valueOf(metodo.name());
          rotasVerificadas.add(metodo.name() + " " + padrao);

          mvc.perform(requisicao(http, caminho))
              .andExpect(status().isUnauthorized())
              .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));

          mvc.perform(requisicao(http, caminho).cookie(cookie(comum)))
              .andExpect(status().isForbidden())
              .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));
        }
      }
    }

    assertThat(rotasVerificadas).hasSizeGreaterThanOrEqualTo(18);
  }

  private static MockHttpServletRequestBuilder requisicao(HttpMethod metodo, String caminho) {
    MockHttpServletRequestBuilder builder = request(metodo, caminho);
    if (metodo != HttpMethod.GET && metodo != HttpMethod.HEAD) {
      builder
          .header(MesmaOrigem.CABECALHO, "1")
          .contentType(MediaType.APPLICATION_JSON)
          .content("{}");
    }
    return builder;
  }

  private static String preencherVariaveis(String padrao) {
    Matcher matcher = VARIAVEL.matcher(padrao);
    StringBuilder sb = new StringBuilder();
    while (matcher.find()) {
      String nome = matcher.group(1);
      String valor = "variante".equals(nome) ? "nitida" : UUID.randomUUID().toString();
      matcher.appendReplacement(sb, valor);
    }
    matcher.appendTail(sb);
    return sb.toString();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
