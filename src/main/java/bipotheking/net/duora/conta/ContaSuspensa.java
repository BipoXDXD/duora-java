package bipotheking.net.duora.conta;

import java.time.Instant;
import java.util.Objects;

/** Publicado na mesma transação em que uma conta passa para {@link EstadoConta#SUSPENSA}. */
public record ContaSuspensa(ContaId conta, String motivo, Instant em) {

  public ContaSuspensa {
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(em, "em");
  }
}
