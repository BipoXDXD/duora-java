package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Códigos estáveis de recusa da moderação. */
public enum CodigoModeracao implements CodigoDeErro {
  CONTEXTO_INEXISTENTE(TipoDeErro.NAO_ENCONTRADO, "Este conteúdo não foi encontrado."),
  DENUNCIA_INVALIDA(TipoDeErro.REGRA_DE_NEGOCIO, "Denúncia inválida."),
  BLOQUEIO_INVALIDO(TipoDeErro.REGRA_DE_NEGOCIO, "Não foi possível registrar o bloqueio.");

  private final TipoDeErro tipo;
  private final String titulo;

  CodigoModeracao(TipoDeErro tipo, String titulo) {
    this.tipo = tipo;
    this.titulo = titulo;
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
    return new ErroDeNegocio(this, titulo);
  }
}
