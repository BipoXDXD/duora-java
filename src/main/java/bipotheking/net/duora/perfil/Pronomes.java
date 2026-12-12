package bipotheking.net.duora.perfil;

import bipotheking.net.duora.nucleo.TextoPorIdioma;

/** Pronomes que a pessoa escolhe mostrar. {@code OUTROS} pede uma descrição curta. */
public enum Pronomes {
  ELA_DELA("ela/dela", "she/her"),
  ELE_DELE("ele/dele", "he/him"),
  ELU_DELU("elu/delu", "they/them"),
  OUTROS("Prefiro descrever", "Prefer to describe");

  private final TextoPorIdioma rotulo;

  Pronomes(String portugues, String ingles) {
    this.rotulo = new TextoPorIdioma(portugues, ingles);
  }

  /** O texto da opção, como a tela o mostra. */
  public TextoPorIdioma rotulo() {
    return rotulo;
  }
}
