package bipotheking.net.duora.encontro;

/** Por que a sala virou lápide. */
enum MotivoEncerramento {
  SAIU("A outra pessoa saiu do terraço."),
  EXPIROU("O terraço ficou muito tempo sem atividade e foi encerrado."),
  TEMPO_ESGOTADO("O tempo deste encontro terminou."),
  CONVITE_EXPIROU("O convite expirou sem resposta."),
  CONTA_EXCLUIDA("A outra pessoa saiu do Duora."),
  CANCELADA("A outra pessoa não chegou a tempo.");

  private final String detalhe;

  MotivoEncerramento(String detalhe) {
    this.detalhe = detalhe;
  }

  String detalhe() {
    return detalhe;
  }
}
