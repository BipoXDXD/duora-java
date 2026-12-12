package bipotheking.net.duora.perfil;

import bipotheking.net.duora.nucleo.TextoPorIdioma;

/**
 * Orientação que a pessoa escolhe informar: dado sensível. {@code OUTRA} pede uma descrição curta.
 */
public enum Orientacao {
  HETEROSSEXUAL("Heterossexual", "Straight"),
  GAY("Gay", "Gay"),
  LESBICA("Lésbica", "Lesbian"),
  BISSEXUAL("Bissexual", "Bisexual"),
  PANSEXUAL("Pansexual", "Pansexual"),
  ASSEXUAL("Assexual", "Asexual"),
  DEMISSEXUAL("Demissexual", "Demisexual"),
  QUEER("Queer", "Queer"),
  QUESTIONANDO("Questionando", "Questioning"),
  OUTRA("Prefiro descrever", "Prefer to describe");

  private final TextoPorIdioma rotulo;

  Orientacao(String portugues, String ingles) {
    this.rotulo = new TextoPorIdioma(portugues, ingles);
  }

  /** O texto da opção, como a tela o mostra. */
  public TextoPorIdioma rotulo() {
    return rotulo;
  }
}
