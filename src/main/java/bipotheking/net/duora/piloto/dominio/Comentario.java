package bipotheking.net.duora.piloto.dominio;

import bipotheking.net.duora.piloto.CodigoPiloto;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Comentário opcional do feedback pós-encontro: 1 a 500 code points após limpeza das pontas, sem
 * caracteres de controle ou formatação bidi, permitindo quebra de linha ({@code \n}).
 */
public record Comentario(String valor) {

  public static final int TAMANHO_MAXIMO = 500;

  public Comentario {
    Objects.requireNonNull(valor, "valor");
    String normalizado = valor.strip();
    if (!normalizado.equals(valor) || normalizado.isEmpty()) {
      throw CodigoPiloto.COMENTARIO_INVALIDO.erro();
    }
    int codePoints = normalizado.codePointCount(0, normalizado.length());
    if (codePoints < 1 || codePoints > TAMANHO_MAXIMO) {
      throw CodigoPiloto.COMENTARIO_INVALIDO.erro();
    }
    for (int i = 0; i < normalizado.length(); ) {
      int cp = normalizado.codePointAt(i);
      if (caractereProibido(cp)) {
        throw CodigoPiloto.COMENTARIO_INVALIDO.erro();
      }
      i += Character.charCount(cp);
    }
  }

  /** Normaliza o texto bruto; nulo ou composto só de espaços devolve vazio. */
  public static Optional<Comentario> de(@Nullable String bruto) {
    if (bruto == null) {
      return Optional.empty();
    }
    String limpo = bruto.strip();
    if (limpo.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new Comentario(limpo));
  }

  private static boolean caractereProibido(int cp) {
    if (cp <= 0x001F) {
      return cp != '\n';
    }
    return (cp >= 0x007F && cp <= 0x009F)
        || Character.isISOControl(cp)
        || (cp >= 0x202A && cp <= 0x202E)
        || (cp >= 0x2066 && cp <= 0x2069);
  }
}
