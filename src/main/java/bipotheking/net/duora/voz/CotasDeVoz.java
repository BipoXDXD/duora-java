package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.ContaId;

/** Limite de taxa compartilhado no PostgreSQL para sinalização e credenciais TURN por conta. */
public interface CotasDeVoz {
  String SINAL = "VOZ_SINAL";
  String CREDENCIAIS = "VOZ_CREDENCIAIS";

  void exigir(ContaId conta, String regra);
}
