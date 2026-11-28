package bipotheking.net.duora.sala.dominio;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.stream.Collectors;

/** O cálculo do movimento da fila a partir das esperas concluídas. */
public final class MovimentoDaFila {

  /** A espera típica olha as pareadas que terminaram nas últimas 24 horas. */
  static final Duration JANELA_DA_ESPERA = Duration.ofHours(24);

  /** Os horários de pico contam as esperas que terminaram nos últimos 14 dias. */
  public static final Duration JANELA_DOS_PICOS = Duration.ofDays(14);

  static final int MINIMO_DE_PAREADAS = 5;
  static final int MINIMO_DE_ENTRADAS = 20;
  static final int HORAS_DE_PICO = 3;

  private static final long MILIS_POR_MINUTO = Duration.ofMinutes(1).toMillis();

  private MovimentoDaFila() {}

  /**
   * A espera típica é a mediana das pareadas com {@code saiuEm} nas últimas 24 horas, em minutos
   * arredondados para cima; vazia com menos de 5. Os picos são as 3 horas do dia, no fuso dado, com
   * mais gente na fila nos últimos 14 dias (empate pela hora menor), em ordem crescente; nenhuma
   * com menos de 20 esperas. Cada espera conta uma vez, na hora da saída: é a única hora que a
   * espera gravada guarda (a entrada é recuada a partir dela), e as esperas duram minutos.
   */
  public static Movimento calcular(List<Espera> esperas, Instant agora, ZoneId fuso) {
    return new Movimento(esperaTipica(esperas, agora), horasDePico(esperas, agora, fuso));
  }

  private static OptionalInt esperaTipica(List<Espera> esperas, Instant agora) {
    Instant desde = agora.minus(JANELA_DA_ESPERA);
    List<Long> duracoes =
        esperas.stream()
            .filter(Espera::pareada)
            .filter(espera -> dentro(espera.saiuEm(), desde, agora))
            .map(espera -> Duration.between(espera.entrouEm(), espera.saiuEm()).toMillis())
            .sorted()
            .toList();
    int n = duracoes.size();
    if (n < MINIMO_DE_PAREADAS) {
      return OptionalInt.empty();
    }
    // A mediana em milissegundos, como fração (soma / divisor), para arredondar só no fim.
    long soma = n % 2 == 1 ? duracoes.get(n / 2) : duracoes.get(n / 2 - 1) + duracoes.get(n / 2);
    long divisor = n % 2 == 1 ? MILIS_POR_MINUTO : 2 * MILIS_POR_MINUTO;
    return OptionalInt.of(Math.toIntExact(Math.ceilDiv(soma, divisor)));
  }

  private static List<Integer> horasDePico(List<Espera> esperas, Instant agora, ZoneId fuso) {
    Instant desde = agora.minus(JANELA_DOS_PICOS);
    List<Integer> horas =
        esperas.stream()
            .map(Espera::saiuEm)
            .filter(saida -> dentro(saida, desde, agora))
            .map(saida -> saida.atZone(fuso).getHour())
            .toList();
    if (horas.size() < MINIMO_DE_ENTRADAS) {
      return List.of();
    }
    Map<Integer, Long> porHora =
        horas.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    return porHora.entrySet().stream()
        .sorted(
            Map.Entry.<Integer, Long>comparingByValue(Comparator.reverseOrder())
                .thenComparing(Map.Entry.comparingByKey()))
        .limit(HORAS_DE_PICO)
        .map(Map.Entry::getKey)
        .sorted()
        .toList();
  }

  private static boolean dentro(Instant instante, Instant desde, Instant agora) {
    return !instante.isBefore(desde) && !instante.isAfter(agora);
  }
}
