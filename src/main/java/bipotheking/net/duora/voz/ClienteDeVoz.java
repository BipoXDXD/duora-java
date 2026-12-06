package bipotheking.net.duora.voz;

import java.util.Objects;
import java.util.UUID;

/** Identidade do documento/sessão que detém a ocupação ativa da conta na chamada. */
public record ClienteDeVoz(UUID sessaoId, UUID clienteId) {

  public ClienteDeVoz {
    Objects.requireNonNull(sessaoId, "sessaoId");
    Objects.requireNonNull(clienteId, "clienteId");
  }
}
