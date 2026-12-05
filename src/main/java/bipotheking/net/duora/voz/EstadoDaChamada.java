package bipotheking.net.duora.voz;

/** Ciclo de vida persistido da chamada de voz 1:1. */
public enum EstadoDaChamada {
  TOCANDO,
  ATIVA,
  ENCERRADA,
  RECUSADA,
  EXPIRADA;

  public boolean viva() {
    return this == TOCANDO || this == ATIVA;
  }

  public boolean terminal() {
    return !viva();
  }
}
