package bipotheking.net.duora.encontro;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Códigos do encontro autenticado; recusa que não revela se existe encontro de outra conta. */
public enum CodigoEncontro implements CodigoDeErro {
  FORA_DE_ENCONTRO(TipoDeErro.NAO_ENCONTRADO, "Fora de encontro", "Você não está em um encontro."),
  INDISPONIVEL(
      TipoDeErro.INDISPONIVEL,
      "Encontro indisponível",
      "O encontro está temporariamente indisponível. Tente de novo."),
  ACAO_DE_ENCONTRO_INVALIDA(
      TipoDeErro.CONFLITO, "Ação inválida", "Essa ação não vale neste momento do encontro.");

  private final TipoDeErro tipo;
  private final String titulo;
  private final String mensagem;

  CodigoEncontro(TipoDeErro tipo, String titulo, String mensagem) {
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
