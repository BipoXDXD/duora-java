package bipotheking.net.duora.conexao;

import bipotheking.net.duora.nucleo.TextoPorIdioma;

/** Os textos fixos que o servidor põe no lugar do que a outra pessoa não escreveu. */
public final class TextosDaConexao {

  public static final TextoPorIdioma SEM_APELIDO = new TextoPorIdioma("Pessoa", "Someone");
  public static final TextoPorIdioma CONVITE =
      new TextoPorIdioma("Convite para um encontro", "Invite to a hangout");

  private TextosDaConexao() {}
}
