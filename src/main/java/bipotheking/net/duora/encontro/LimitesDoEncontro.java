package bipotheking.net.duora.encontro;

import java.time.Duration;
import java.util.Objects;

/** Tempos do encontro com conta; não altera os limites operacionais do terraço anônimo. */
public record LimitesDoEncontro(
    Duration duracao,
    Duration aviso,
    Duration conviteSemConvidado,
    Duration pedidoDeEncerrar,
    Duration presenca,
    Duration lapide) {
  public static final LimitesDoEncontro PADRAO =
      new LimitesDoEncontro(
          Duration.ofMinutes(30),
          Duration.ofMinutes(5),
          Duration.ofMinutes(30),
          Duration.ofSeconds(60),
          Duration.ofSeconds(15),
          Duration.ofMinutes(5));

  public LimitesDoEncontro {
    Objects.requireNonNull(duracao);
    Objects.requireNonNull(aviso);
    Objects.requireNonNull(conviteSemConvidado);
    Objects.requireNonNull(pedidoDeEncerrar);
    Objects.requireNonNull(presenca);
    Objects.requireNonNull(lapide);
  }
}
