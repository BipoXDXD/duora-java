package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.ContaId;

/** Porta de corte transacional de chamadas e ocupações de voz já autorizada pelo módulo dono. */
public interface CorteDeVoz {

  int encerrarContextoJaAutorizado(ContextoDeVoz contexto);

  int encerrarDaContaJaAutorizada(ContaId conta);

  void reunirNaTransacao();

  void drenarNaTransacao();
}
