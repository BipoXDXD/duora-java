package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.mock;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.json.JsonMapper;

class TraducaoDeProblemasTest {

  private static final String SEM_TRADUCAO = "Frase que ninguém traduziu.";

  private final MensagensEmIngles ingles = new MensagensEmIngles(JsonMapper.builder().build());

  @Test
  void fraseSemTraducaoSaiEmPortuguesEmProducao() {
    ProblemDetail problema = problema(SEM_TRADUCAO);

    responder(new TraducaoDeProblemas(ingles, false), problema, "en");

    assertThat(problema.getDetail()).isEqualTo(SEM_TRADUCAO);
    assertThat(problema.getProperties()).containsEntry("mensagem", SEM_TRADUCAO);
  }

  @Test
  void noModoEstritoFraseSemTraducaoLancaAteEmPortugues() {
    assertThatIllegalStateException()
        .isThrownBy(
            () -> responder(new TraducaoDeProblemas(ingles, true), problema(SEM_TRADUCAO), "pt"))
        .withMessageContaining(SEM_TRADUCAO);
  }

  @Test
  void motivoFixoDaContaSuspensaETraduzido() {
    ProblemDetail problema = problema("Entre para continuar.");
    problema.setProperty("motivo", "Violação dos termos de uso.");

    responder(new TraducaoDeProblemas(ingles, false), problema, "en");

    assertThat(problema.getProperties().get("motivo"))
        .asString()
        .isNotBlank()
        .isNotEqualTo("Violação dos termos de uso.");
  }

  private static ProblemDetail problema(String mensagem) {
    ProblemDetail problema = ProblemDetail.forStatus(400);
    problema.setTitle("Não autenticado");
    problema.setDetail(mensagem);
    problema.setProperty("mensagem", mensagem);
    return problema;
  }

  private static void responder(TraducaoDeProblemas traducao, ProblemDetail corpo, String idioma) {
    MockHttpServletRequest pedido = new MockHttpServletRequest();
    pedido.setCookies(new Cookie("idioma", idioma));
    traducao.beforeBodyWrite(
        corpo,
        mock(MethodParameter.class),
        MediaType.APPLICATION_PROBLEM_JSON,
        JacksonJsonHttpMessageConverter.class,
        new ServletServerHttpRequest(pedido),
        mock(ServerHttpResponse.class));
  }
}
