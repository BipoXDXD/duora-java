package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;

/** Persistência de bloqueios entre contas. */
public interface RepositorioDeBloqueios {

  /** Grava o bloqueio se ainda não existir; retorna {@code true} quando uma linha nova entra. */
  boolean registrarSeInexistente(ContaId quem, ContaId alvo, Instant criadoEm);

  boolean bloqueadoEntre(ContaId a, ContaId b);
}
