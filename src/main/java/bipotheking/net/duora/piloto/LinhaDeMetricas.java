package bipotheking.net.duora.piloto;

import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

/** Linha diária de métricas consolidadas (ou calculadas na hora para o dia corrente). */
public record LinhaDeMetricas(LocalDate dia, Map<String, Long> valores) {

  public LinhaDeMetricas {
    Objects.requireNonNull(dia, "dia");
    Objects.requireNonNull(valores, "valores");
    valores = Map.copyOf(valores);
  }
}
