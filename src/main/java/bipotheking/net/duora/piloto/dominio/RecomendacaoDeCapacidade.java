package bipotheking.net.duora.piloto.dominio;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Sugere o próximo degrau de capacidade ({@code 3 -> 5 -> 10}) quando há demanda reprimida por 3
 * dias seguidos sem degradação de moderação.
 */
public final class RecomendacaoDeCapacidade {

  private static final int TETO = 10;
  private static final int DIAS_NECESSARIOS = 3;
  private static final Duration ESPERA_LIMITE_PADRAO = Duration.ofMinutes(10);
  private static final double SLA_MINIMO_PADRAO = 0.90;

  private RecomendacaoDeCapacidade() {}

  public static OptionalInt recomendar(int atual, List<DiaDeOperacao> ultimos3) {
    return recomendar(atual, ultimos3, ESPERA_LIMITE_PADRAO, SLA_MINIMO_PADRAO);
  }

  public static OptionalInt recomendar(
      int atual, List<DiaDeOperacao> ultimos3, Duration esperaLimite, double slaMinimo) {
    Objects.requireNonNull(ultimos3, "ultimos3");
    Objects.requireNonNull(esperaLimite, "esperaLimite");
    if (atual >= TETO || ultimos3.size() < DIAS_NECESSARIOS) {
      return OptionalInt.empty();
    }
    List<DiaDeOperacao> janela =
        ultimos3.stream()
            .sorted(Comparator.comparing(DiaDeOperacao::dia))
            .skip(ultimos3.size() - (long) DIAS_NECESSARIOS)
            .toList();
    boolean todosQualificam =
        janela.stream()
            .allMatch(dia ->
                dia.esperaMaximaPorVaga().compareTo(esperaLimite) > 0
                    && (Double.isNaN(dia.sla()) || dia.sla() >= slaMinimo)
                    && !dia.urgenteVencida());
    if (!todosQualificam) {
      return OptionalInt.empty();
    }
    if (atual < 3) {
      return OptionalInt.of(3);
    }
    if (atual < 5) {
      return OptionalInt.of(5);
    }
    return OptionalInt.of(TETO);
  }
}
