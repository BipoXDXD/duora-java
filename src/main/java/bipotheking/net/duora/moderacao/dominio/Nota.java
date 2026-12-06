package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.moderacao.CodigoModeracao;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Nota interna de auditoria administrativa (1 a 500 code points, sem controle exceto quebra de
 * linha).
 */
public record Nota(String valor) {

  public static final int TAMANHO_MAXIMO = 500;

  public Nota {
    valor = validar(valor);
  }

  public static Optional<Nota> de(@Nullable String bruto) {
    if (bruto == null || bruto.isBlank()) {
      return Optional.empty();
    }
    return Optional.of(new Nota(bruto));
  }

  private static String validar(@Nullable String bruto) {
    if (bruto == null) {
      throw CodigoModeracao.NOTA_INVALIDA.erro();
    }
    String limpo = bruto.strip();
    if (limpo.isEmpty() || limpo.codePointCount(0, limpo.length()) > TAMANHO_MAXIMO) {
      throw CodigoModeracao.NOTA_INVALIDA.erro();
    }
    for (int i = 0; i < limpo.length(); ) {
      int cp = limpo.codePointAt(i);
      if (caractereProibido(cp)) {
        throw CodigoModeracao.NOTA_INVALIDA.erro();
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
