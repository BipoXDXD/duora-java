package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** HSTS só sai em HTTPS (RFC 6797, 7.2) e vale só para o host, sem arrastar os subdomínios. */
class HstsTest {

  private static final String HSTS = "Strict-Transport-Security";

  @Test
  void httpsPedeHttpsPorUmAnoSoNesteHost() throws Exception {
    assertThat(filtrar(true).getHeader(HSTS)).isEqualTo("max-age=31536000");
  }

  @Test
  void httpNaoMandaHsts() throws Exception {
    assertThat(filtrar(false).getHeader(HSTS)).isNull();
  }

  private static MockHttpServletResponse filtrar(boolean seguro) throws Exception {
    MockHttpServletRequest requisicao = new MockHttpServletRequest("GET", "/");
    requisicao.setSecure(seguro);
    MockHttpServletResponse resposta = new MockHttpServletResponse();
    new CabecalhosDeSeguranca().doFilter(requisicao, resposta, new MockFilterChain());
    return resposta;
  }
}
