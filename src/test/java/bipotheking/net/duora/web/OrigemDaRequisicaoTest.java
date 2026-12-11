package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.nucleo.Origem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

class OrigemDaRequisicaoTest {

  private static final String CABECALHO_DA_PORTA = "X-Visitor-Port";

  private final OrigemDaRequisicao origemDaRequisicao = new OrigemDaRequisicao("");
  private final OrigemDaRequisicao atrasDoProxy = new OrigemDaRequisicao(CABECALHO_DA_PORTA);

  private static MockHttpServletRequest requisicaoDe(String ip, int porta) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setRemoteAddr(ip);
    request.setRemotePort(porta);
    return request;
  }

  @Test
  void usaEnderecoEPortaRemotos() {
    Origem origem = origemDaRequisicao.de(requisicaoDe("203.0.113.7", 51234));

    assertThat(origem).isEqualTo(new Origem("203.0.113.7", 51234));
  }

  @Test
  void tiraOZoneIdDoIpv6() {
    Origem origem = origemDaRequisicao.de(requisicaoDe("fe80::1%en0", 51234));

    assertThat(origem).isEqualTo(new Origem("fe80::1", 51234));
  }

  @Test
  void ignoraXForwardedFor() {
    MockHttpServletRequest request = requisicaoDe("203.0.113.7", 51234);
    request.addHeader("X-Forwarded-For", "198.51.100.9");

    assertThat(origemDaRequisicao.de(request).ip()).isEqualTo("203.0.113.7");
  }

  @Test
  void ignoraCfConnectingIp() {
    MockHttpServletRequest request = requisicaoDe("203.0.113.7", 51234);
    request.addHeader("CF-Connecting-IP", "198.51.100.9");

    assertThat(origemDaRequisicao.de(request).ip()).isEqualTo("203.0.113.7");
  }

  @Test
  void semCabecalhoConfiguradoIgnoraAPortaInformada() {
    MockHttpServletRequest request = requisicaoDe("203.0.113.7", 51234);
    request.addHeader(CABECALHO_DA_PORTA, "40000");

    assertThat(origemDaRequisicao.de(request).porta()).isEqualTo(51234);
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 40000, 65535})
  void atrasDoProxyUsaAPortaDoVisitante(int porta) {
    MockHttpServletRequest request = requisicaoDe("203.0.113.7", 51234);
    request.addHeader(CABECALHO_DA_PORTA, Integer.toString(porta));

    assertThat(atrasDoProxy.de(request)).isEqualTo(new Origem("203.0.113.7", porta));
  }

  /** A porta do proxy gravada como se fosse a do visitante apontaria para a pessoa errada. */
  @Test
  void atrasDoProxySemOCabecalhoAPortaEDesconhecida() {
    assertThat(atrasDoProxy.de(requisicaoDe("203.0.113.7", 51234)).porta()).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "abc", "-1", "65536", "99999999999", "40000, 40001"})
  void atrasDoProxyPortaInvalidaEDesconhecida(String valor) {
    MockHttpServletRequest request = requisicaoDe("203.0.113.7", 51234);
    request.addHeader(CABECALHO_DA_PORTA, valor);

    assertThat(atrasDoProxy.de(request).porta()).isZero();
  }
}
