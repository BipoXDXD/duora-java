package bipotheking.net.duora.e2e;

/** Padrões que o Playwright repassa ao navegador, avaliados como regex JavaScript. */
public final class RegexDoNavegador {

  private RegexDoNavegador() {}

  /** Escapa um texto: {@code Pattern.quote} não serve, o JavaScript não entende {@code \Q…\E}. */
  public static String literal(String texto) {
    return texto.replaceAll("[\\\\^$.|?*+()\\[\\]{}]", "\\\\$0");
  }
}
