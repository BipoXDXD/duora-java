package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.nucleo.Idioma;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

class IdiomaDoPedidoTest {

  private final MockHttpServletRequest pedido = new MockHttpServletRequest();

  @ParameterizedTest
  @CsvSource({"en, EN", "pt, PT", "fr, PT", "EN, PT", "'', PT"})
  void valorDoCookieDecideEODesconhecidoDaPortugues(String valor, Idioma esperado) {
    pedido.setCookies(new Cookie("outro", "en"), new Cookie("idioma", valor));

    assertThat(IdiomaDoPedido.de(pedido)).isEqualTo(esperado);
  }

  @Test
  void semCookieEPortugues() {
    assertThat(IdiomaDoPedido.de(pedido)).isEqualTo(Idioma.PT);
  }

  @Test
  void cookieRepetidoValeOPrimeiro() {
    pedido.setCookies(new Cookie("idioma", "en"), new Cookie("idioma", "pt"));

    assertThat(IdiomaDoPedido.de(pedido)).isEqualTo(Idioma.EN);
  }
}
