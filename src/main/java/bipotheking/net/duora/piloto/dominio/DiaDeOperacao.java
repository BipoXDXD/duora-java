package bipotheking.net.duora.piloto.dominio;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Objects;

/** Retrato operacional de um dia fechado para decidir aumento gradual de capacidade. */
public record DiaDeOperacao(
    LocalDate dia, Duration esperaMaximaPorVaga, double sla, boolean urgenteVencida) {

  public DiaDeOperacao {
    Objects.requireNonNull(dia, "dia");
    Objects.requireNonNull(esperaMaximaPorVaga, "esperaMaximaPorVaga");
  }
}
