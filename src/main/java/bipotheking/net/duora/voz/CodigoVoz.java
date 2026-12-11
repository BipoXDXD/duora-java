package bipotheking.net.duora.voz;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Códigos HTTP estáveis da API e sinalização de voz. */
public enum CodigoVoz implements CodigoDeErro {
  SDP_INVALIDO(
      TipoDeErro.REGRA_DE_NEGOCIO, "SDP inválido", "A descrição de mídia de voz é inválida."),
  SINAL_INVALIDO(
      TipoDeErro.REGRA_DE_NEGOCIO, "Sinal inválido", "Os dados de sinalização são inválidos."),
  CANDIDATO_INVALIDO(
      TipoDeErro.REGRA_DE_NEGOCIO,
      "Candidato ICE inválido",
      "O candidato de rede informado é inválido."),
  VOZ_FORA_DO_AR(
      TipoDeErro.INDISPONIVEL,
      "Voz fora do ar",
      "A voz está fora do ar agora. Vocês podem continuar pelo chat.");

  private final TipoDeErro tipo;
  private final String titulo;
  private final String mensagem;

  CodigoVoz(TipoDeErro tipo, String titulo, String mensagem) {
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
