package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.nucleo.CodigoDeErro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;

/** Códigos estáveis de recusa da moderação. */
public enum CodigoModeracao implements CodigoDeErro {
  CONTEXTO_INEXISTENTE(TipoDeErro.NAO_ENCONTRADO, "Este conteúdo não foi encontrado."),
  DENUNCIA_INVALIDA(TipoDeErro.REGRA_DE_NEGOCIO, "Denúncia inválida."),
  BLOQUEIO_INVALIDO(TipoDeErro.REGRA_DE_NEGOCIO, "Não foi possível registrar o bloqueio."),
  DENUNCIA_INEXISTENTE(TipoDeErro.NAO_ENCONTRADO, "Denúncia não encontrada."),
  DENUNCIA_JA_RESOLVIDA(TipoDeErro.CONFLITO, "Outra pessoa já decidiu esta denúncia."),
  NOTA_INVALIDA(TipoDeErro.REGRA_DE_NEGOCIO, "A nota pode ter até 500 caracteres."),
  RECURSO_INDISPONIVEL(
      TipoDeErro.REGRA_DE_NEGOCIO, "Este link de revisão não é válido ou já expirou."),
  RECURSO_INEXISTENTE(TipoDeErro.NAO_ENCONTRADO, "Pedido de revisão não encontrado."),
  RECURSO_CEDO_DEMAIS(
      TipoDeErro.CONFLITO, "A revisão de banimento só pode ser decidida após 24 horas."),
  RECURSO_JA_DECIDIDO(TipoDeErro.CONFLITO, "Este pedido de revisão já foi decidido."),
  CASO_INEXISTENTE(TipoDeErro.NAO_ENCONTRADO, "Caso não encontrado."),
  MATERIAL_INDISPONIVEL(TipoDeErro.NAO_ENCONTRADO, "Material preservado não disponível."),
  PROTOCOLO_OBRIGATORIO(
      TipoDeErro.CONFLITO, "Registre o protocolo de reporte antes de apagar o material."),
  PROTOCOLO_INVALIDO(
      TipoDeErro.REGRA_DE_NEGOCIO, "Informe um protocolo válido (1 a 120 caracteres)."),
  DENUNCIA_PUBLICA_INEXISTENTE(TipoDeErro.NAO_ENCONTRADO, "Denúncia pública não encontrada."),
  DENUNCIA_PUBLICA_JA_RESOLVIDA(TipoDeErro.CONFLITO, "Esta denúncia pública já foi resolvida."),
  ACESSO_NEGADO(TipoDeErro.PROIBIDO, "Você não pode decidir uma denúncia contra a própria conta.");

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
