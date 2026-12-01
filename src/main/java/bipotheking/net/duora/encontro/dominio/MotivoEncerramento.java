package bipotheking.net.duora.encontro.dominio;

/** Motivo interno do novo encontro; não é um DTO nem o motivo do terraço legado. */
public enum MotivoEncerramento {
  TEMPO_ESGOTADO,
  ACORDO,
  SAIU,
  DENUNCIA,
  BLOQUEIO,
  SUSPENSAO,
  CONVITE_EXPIROU,
  CANCELADO
}
