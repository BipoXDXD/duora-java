package bipotheking.net.duora.chat;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Códigos de erro do chat do encontro. */
public enum CodigoChat implements CodigoDeErro {
  ENCONTRO_SEM_CHAT(
      TipoDeErro.CONFLITO,
      "Encontro sem chat",
      "O chat só funciona enquanto o encontro está em andamento."),
  IMAGENS_DESLIGADAS(
      TipoDeErro.CONFLITO,
      "Imagens desligadas",
      "As imagens só são liberadas quando os dois permitem."),
  IMAGEM_INEXISTENTE(TipoDeErro.NAO_ENCONTRADO, "Imagem inexistente", "Esta imagem não existe."),
  IMAGEM_RECUSADA(
      TipoDeErro.REGRA_DE_NEGOCIO,
      "Imagem recusada",
      "Esta imagem parece violar as regras e não foi enviada.");

  private final TipoDeErro tipo;
  private final String titulo;
  private final String mensagem;

  CodigoChat(TipoDeErro tipo, String titulo, String mensagem) {
    this.tipo = tipo;
    this.titulo = titulo;
    this.mensagem = mensagem;
  }

  @Override
  public TipoDeErro tipo() {
    return tipo;
  }

  @Override
  public String titulo() {
    return titulo;
  }

  public ErroDeNegocio erro() {
    return new ErroDeNegocio(this, mensagem);
  }
}
