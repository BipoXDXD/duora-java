package bipotheking.net.duora.encontro.dominio;

/** Motivo interno do novo encontro; não é um DTO nem o motivo do terraço legado. */
public enum MotivoEncerramento {
  TEMPO_ESGOTADO,
  ACORDO,
  SAIU,
  DENUNCIA,
  BLOQUEIO,
  SUSPENSAO,
  BANIMENTO,
  CONVITE_EXPIROU,
  CANCELADO;

  /**
   * O motivo que pode aparecer para quem não provocou a saída nem moderação; saídas e moderação
   * viram {@code "TERMINOU"} para não revelar o que aconteceu.
   */
  public String paraQuemFicou() {
    return switch (this) {
      case TEMPO_ESGOTADO -> "TEMPO_ESGOTADO";
      case ACORDO -> "ACORDO";
      case CONVITE_EXPIROU -> "CONVITE_EXPIROU";
      case CANCELADO -> "CANCELADO";
      case SAIU, DENUNCIA, BLOQUEIO, SUSPENSAO, BANIMENTO -> "TERMINOU";
    };
  }
}
