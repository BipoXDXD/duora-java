package bipotheking.net.duora.nucleo;

import java.util.Objects;

/** O mesmo texto nos idiomas do Duora. Quem o cria escreve os dois. */
public record TextoPorIdioma(String portugues, String ingles) {

  public TextoPorIdioma {
    Objects.requireNonNull(portugues, "portugues");
    Objects.requireNonNull(ingles, "ingles");
  }

  /** O que a própria pessoa escreveu: sai igual em todos os idiomas. */
  public static TextoPorIdioma livre(String texto) {
    return new TextoPorIdioma(texto, texto);
  }

  public String em(Idioma idioma) {
    return switch (idioma) {
      case PT -> portugues;
      case EN -> ingles;
    };
  }
}
