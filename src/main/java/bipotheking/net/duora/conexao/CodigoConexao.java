package bipotheking.net.duora.conexao;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Códigos estáveis de recusa da decisão privada e das conexões. */
public enum CodigoConexao implements CodigoDeErro {
  DECISAO_INEXISTENTE(TipoDeErro.NAO_ENCONTRADO, "Decisão não encontrada."),
  DECISAO_JA_REGISTRADA(TipoDeErro.CONFLITO, "Sua decisão já foi registrada."),
  CONEXAO_INEXISTENTE(TipoDeErro.NAO_ENCONTRADO, "Conexão não encontrada."),
  MENSAGEM_INVALIDA(TipoDeErro.REGRA_DE_NEGOCIO, "Mensagem inválida.");

  private final TipoDeErro tipo;
  private final String titulo;

  CodigoConexao(TipoDeErro tipo, String titulo) {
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
