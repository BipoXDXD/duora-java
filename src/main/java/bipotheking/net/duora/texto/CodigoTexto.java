package bipotheking.net.duora.texto;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Códigos de erro de validação de texto livre. */
public enum CodigoTexto implements CodigoDeErro {
  TEXTO_INVALIDO(TipoDeErro.REGRA_DE_NEGOCIO, "Texto inválido", "O texto enviado não é válido.");

  private final TipoDeErro tipo;
  private final String titulo;
  private final String mensagem;

  CodigoTexto(TipoDeErro tipo, String titulo, String mensagem) {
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
