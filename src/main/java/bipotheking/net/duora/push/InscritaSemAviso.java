package bipotheking.net.duora.push;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Uma conta inscrita sem aviso recente, com a hora do último aviso dela ({@code null} se nunca foi
 * avisada). Também é o cursor da página seguinte de {@link
 * InscricoesDePush#inscritasSemAvisoDesde}.
 */
public record InscritaSemAviso(ContaId conta, @Nullable Instant ultimoAviso) {

  public InscritaSemAviso {
    Objects.requireNonNull(conta, "conta");
  }
}
