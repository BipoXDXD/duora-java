package bipotheking.net.duora.voz;

import bipotheking.net.duora.voz.ConfiguracaoTurn.Provedor;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** TURN REST: HMAC-SHA1/Base64 sobre expiração e nonce, sem identidade da conta/chamada. */
public final class CoturnRestAdapter implements CredenciaisTurn {
  private static final long TTL_SEGUNDOS = 600;
  private final List<String> urls;
  private final String segredo;

  public CoturnRestAdapter(ConfiguracaoTurn configuracao) {
    if (configuracao.provedor() != Provedor.COTURN) {
      throw new IllegalArgumentException("duora.turn.provedor não é coturn");
    }
    this.urls = configuracao.urls();
    this.segredo = Objects.requireNonNull(configuracao.segredo(), "duora.turn.segredo");
  }

  @Override
  public IceServers gerar(UUID chamadaId, UUID nonce, Instant agora) {
    Objects.requireNonNull(chamadaId, "chamadaId");
    Objects.requireNonNull(nonce, "nonce");
    Objects.requireNonNull(agora, "agora");
    String username = (agora.getEpochSecond() + TTL_SEGUNDOS) + ":" + nonce;
    byte[] chave = segredo.getBytes(StandardCharsets.UTF_8);
    try {
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(chave, "HmacSHA1"));
      String credential =
          Base64.getEncoder()
              .encodeToString(mac.doFinal(username.getBytes(StandardCharsets.UTF_8)));
      return new IceServers(urls, username, credential, TTL_SEGUNDOS);
    } catch (GeneralSecurityException falha) {
      throw new IllegalStateException("HMAC-SHA1 indisponível para TURN");
    } finally {
      Arrays.fill(chave, (byte) 0);
    }
  }
}
