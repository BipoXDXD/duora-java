package bipotheking.net.duora.texto;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.texto.Segmento.Link;
import bipotheking.net.duora.texto.Segmento.Texto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LinksTest {

  @Test
  void extraiLinkComPontuacaoFinalForaDoLink() {
    assertThat(Links.segmentar("veja https://exemplo.com/a."))
        .containsExactly(
            new Texto("veja "), new Link("https://exemplo.com/a", "exemplo.com"), new Texto("."));
  }

  @Test
  void normalizaDominioParaMinusculas() {
    assertThat(Links.segmentar("HTTP://EXEMPLO.COM"))
        .containsExactly(new Link("HTTP://EXEMPLO.COM", "exemplo.com"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "javascript:alert(1)",
        "data:text/html,<b>",
        "www.exemplo.com",
        "ftp://x.com",
        "https://banco.com@golpe.example/"
      })
  void naoTransformaEsquemaProibidoOuUserinfoEmLink(String entrada) {
    assertThat(Links.segmentar(entrada)).containsExactly(new Texto(entrada));
  }

  @Test
  void converteDominioIdnParaPunycodeEmMinusculas() {
    assertThat(Links.segmentar("https://пример.рф/a"))
        .containsExactly(new Link("https://пример.рф/a", "xn--e1afmkfd.xn--p1ai"));
  }

  @Test
  void urlMaiorQueLimiteViraTexto() {
    String longa = "https://exemplo.com/" + "a".repeat(2980);

    assertThat(Links.segmentar(longa)).containsExactly(new Texto(longa));
  }

  @Test
  void preservaParentesesExternosForaDoLinkEMantemBalanceados() {
    assertThat(Links.segmentar("(https://exemplo.com)"))
        .containsExactly(
            new Texto("("), new Link("https://exemplo.com", "exemplo.com"), new Texto(")"));
    assertThat(Links.segmentar("https://exemplo.com/a_(b)"))
        .containsExactly(new Link("https://exemplo.com/a_(b)", "exemplo.com"));
  }

  @Test
  void segmentaDoisLinksNaMesmaMensagem() {
    assertThat(Links.segmentar("veja https://a.example e http://b.example/2!"))
        .containsExactly(
            new Texto("veja "),
            new Link("https://a.example", "a.example"),
            new Texto(" e "),
            new Link("http://b.example/2", "b.example"),
            new Texto("!"));
  }
}
