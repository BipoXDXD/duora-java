package bipotheking.net.duora.web;

import bipotheking.net.duora.nucleo.Idioma;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;

/**
 * O idioma em que responder: o do primeiro cookie {@code idioma}. Ausente ou desconhecido dá
 * português. Espelha {@code lerIdioma} de {@code idioma.ts}.
 */
public final class IdiomaDoPedido {

  private static final String NOME = "idioma";

  private IdiomaDoPedido() {}

  public static Idioma de(HttpServletRequest pedido) {
    Cookie[] cookies = pedido.getCookies();
    if (cookies == null) {
      return Idioma.PT;
    }
    return Arrays.stream(cookies)
        .filter(cookie -> NOME.equals(cookie.getName()))
        .findFirst()
        .flatMap(cookie -> Idioma.deCodigo(cookie.getValue()))
        .orElse(Idioma.PT);
  }
}
