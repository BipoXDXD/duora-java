package bipotheking.net.duora.admin;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Códigos estáveis de recusa da área administrativa restrita. */
public enum CodigoAdmin implements CodigoDeErro {
  ACESSO_NEGADO(
      TipoDeErro.PROIBIDO, "Acesso negado", "Você não tem permissão para acessar esta área."),
  REAUTENTICACAO_NECESSARIA(
      TipoDeErro.PROIBIDO,
      "Reautenticação necessária",
      "Sua sessão administrativa expirou. Entre novamente para continuar."),
  CLIPE_INEXISTENTE(
      TipoDeErro.NAO_ENCONTRADO, "Clipe inexistente", "Esta evidência não está disponível."),
  PAGINA_INVALIDA(
      TipoDeErro.REGRA_DE_NEGOCIO, "Página inválida", "Informe uma página entre 0 e 100."),
  IMAGEM_INEXISTENTE(
      TipoDeErro.NAO_ENCONTRADO, "Imagem inexistente", "Esta imagem não está disponível.");

  private final TipoDeErro tipo;
  private final String titulo;
  private final String mensagem;

  CodigoAdmin(TipoDeErro tipo, String titulo, String mensagem) {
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
