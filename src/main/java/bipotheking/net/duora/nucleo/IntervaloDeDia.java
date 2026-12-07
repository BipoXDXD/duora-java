package bipotheking.net.duora.nucleo;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/** Dia civil no fuso de São Paulo convertido para o intervalo meio-aberto {@code [inicio, fim)}. */
public record IntervaloDeDia(LocalDate dia, Instant inicio, Instant fim) {

  public static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

  public IntervaloDeDia {
    Objects.requireNonNull(dia, "dia");
    Objects.requireNonNull(inicio, "inicio");
    Objects.requireNonNull(fim, "fim");
    if (!inicio.isBefore(fim)) {
      throw new IllegalArgumentException("Intervalo inválido: inicio precisa preceder fim");
    }
  }

  public static IntervaloDeDia de(LocalDate dia) {
    Objects.requireNonNull(dia, "dia");
    Instant inicio = dia.atStartOfDay(FUSO).toInstant();
    Instant fim = dia.plusDays(1).atStartOfDay(FUSO).toInstant();
    return new IntervaloDeDia(dia, inicio, fim);
  }
}
