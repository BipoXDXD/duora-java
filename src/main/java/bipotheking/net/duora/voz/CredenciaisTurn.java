package bipotheking.net.duora.voz;

import java.time.Instant;
import java.util.UUID;

/** Credencial efêmera gerada a partir do instante autorizado recebido pelo chamador. */
public interface CredenciaisTurn {
  IceServers gerar(UUID chamadaId, UUID nonce, Instant agora);
}
