package bipotheking.net.duora.perfil;

import bipotheking.net.duora.conta.ContaId;

/** Consulta P4 no dono da conexão, sem depender de seu domínio ou manter autorização em cache. */
public interface ConexaoParaFoto {

  boolean ativaEntre(ContaId quemVe, ContaId titular);
}
