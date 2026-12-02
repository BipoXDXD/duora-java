package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;

/** Publicado na mesma transação em que um bloqueio é registrado. */
public record BloqueioRegistrado(ContaId quem, ContaId alvo) {

  public BloqueioRegistrado {
    Objects.requireNonNull(quem, "quem");
    Objects.requireNonNull(alvo, "alvo");
  }
}
