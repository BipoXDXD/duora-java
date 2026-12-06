package bipotheking.net.duora.conta;

import java.time.Instant;
import java.util.Objects;

/** Evento publicado na transação quando uma conta é banida. */
public record ContaBanida(ContaId conta, Instant em) {

  public ContaBanida {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(em, "em");
  }
}
