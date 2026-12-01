package bipotheking.net.duora.encontro;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Recusa que não revela se existe encontro de outra conta. */
public enum CodigoEncontro implements CodigoDeErro {
  FORA_DE_ENCONTRO;

  @Override
  public TipoDeErro tipo() {
    return TipoDeErro.NAO_ENCONTRADO;
  }

  @Override
  public String titulo() {
    return "Fora de encontro";
  }

  ErroDeNegocio erro() {
    return new ErroDeNegocio(this, "Você não está em um encontro.");
  }
}
