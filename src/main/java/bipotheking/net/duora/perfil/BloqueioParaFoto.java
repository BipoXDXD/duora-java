package bipotheking.net.duora.perfil;

import bipotheking.net.duora.conta.ContaId;

/** Consulta se há bloqueio em qualquer sentido entre duas contas. */
public interface BloqueioParaFoto {

  boolean bloqueado(ContaId a, ContaId b);
}
