package bipotheking.net.duora.texto;

import org.jspecify.annotations.Nullable;

/** Normaliza e valida texto livre enviado por usuários (code points, controles e bidi). */
public final class TextoDeUsuario {

  private TextoDeUsuario() {}

  public static String validar(@Nullable String bruto, int maximo) {
    if (maximo < 1) {
      throw new IllegalArgumentException("Limite máximo deve ser positivo");
    }
    if (bruto == null) {
      throw CodigoTexto.TEXTO_INVALIDO.erro();
    }
    String limpo = bruto.strip();
    if (limpo.isEmpty()) {
      throw CodigoTexto.TEXTO_INVALIDO.erro();
    }
    int quantidade = limpo.codePointCount(0, limpo.length());
    if (quantidade > maximo) {
      throw CodigoTexto.TEXTO_INVALIDO.erro();
    }
    for (int i = 0; i < limpo.length(); ) {
      int cp = limpo.codePointAt(i);
      if (caractereProibido(cp)) {
        throw CodigoTexto.TEXTO_INVALIDO.erro();
      }
      i += Character.charCount(cp);
    }
    return limpo;
  }

  private static boolean caractereProibido(int cp) {
    if (cp <= 0x001F) {
      return cp != '\n';
    }
    return (cp >= 0x007F && cp <= 0x009F)
        || (cp >= 0x202A && cp <= 0x202E)
        || (cp >= 0x2066 && cp <= 0x2069);
  }
}
