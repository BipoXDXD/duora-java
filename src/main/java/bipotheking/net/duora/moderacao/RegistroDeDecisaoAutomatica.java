package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;

/** Registra recusa automática da conta quando uma ação de segurança encerra o encontro. */
public interface RegistroDeDecisaoAutomatica {

  void registrarAutomatica(String encontroId, ContaId quem);
}
