package bipotheking.net.duora.piloto;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Códigos de recusa estáveis do módulo piloto. */
public enum CodigoPiloto implements CodigoDeErro {
  ENCONTRO_INEXISTENTE(
      TipoDeErro.NAO_ENCONTRADO,
      "Encontro inexistente",
      "Este encontro não está disponível para receber feedback."),
  FEEDBACK_JA_REGISTRADO(
      TipoDeErro.CONFLITO,
      "Feedback já registrado",
      "Você já registrou seu feedback para este encontro."),
  FEEDBACK_FORA_DO_PRAZO(
      TipoDeErro.REGRA_DE_NEGOCIO,
      "Prazo de feedback encerrado",
      "O prazo de 7 dias para enviar feedback deste encontro já terminou."),
  COMENTARIO_INVALIDO(
      TipoDeErro.REGRA_DE_NEGOCIO,
      "Comentário inválido",
      "O comentário pode ter até 500 caracteres e não aceita caracteres de controle."),
  CAPACIDADE_INVALIDA(
      TipoDeErro.REGRA_DE_NEGOCIO, "Capacidade inválida", "A capacidade vai de 1 a 50 encontros."),
  INTERVALO_INVALIDO(
      TipoDeErro.REGRA_DE_NEGOCIO,
      "Intervalo inválido",
      "O intervalo de consulta deve ter no máximo 90 dias e a data inicial não pode ser"
          + " posterior à final.");

  private final TipoDeErro tipo;
  private final String titulo;
  private final String mensagem;

  CodigoPiloto(TipoDeErro tipo, String titulo, String mensagem) {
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
