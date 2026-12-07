package bipotheking.net.duora.piloto.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class RecomendacaoDeCapacidadeTest {

  private static final Duration LIMITE = Duration.ofMinutes(10);
  private static final double SLA_MINIMO = 0.90;
  private static final LocalDate D1 = LocalDate.of(2026, 11, 20);
  private static final LocalDate D2 = LocalDate.of(2026, 11, 21);
  private static final LocalDate D3 = LocalDate.of(2026, 11, 22);

  @ParameterizedTest(name = "{0}")
  @MethodSource("casos")
  void recomendaProximoDegrauQuandoElegivel(
      String descricao, int atual, List<DiaDeOperacao> dias, OptionalInt esperado) {
    assertThat(RecomendacaoDeCapacidade.recomendar(atual, dias, LIMITE, SLA_MINIMO))
        .isEqualTo(esperado);
  }

  static Stream<Arguments> casos() {
    List<DiaDeOperacao> tresDiasQuentes =
        List.of(
            new DiaDeOperacao(D1, Duration.ofMinutes(11), 0.95, false),
            new DiaDeOperacao(D2, Duration.ofMinutes(12), 0.90, false),
            new DiaDeOperacao(D3, Duration.ofSeconds(601), 1.00, false));

    return Stream.of(
        Arguments.of(
            "atual 3 com 3 dias de espera > 10m -> 5", 3, tresDiasQuentes, OptionalInt.of(5)),
        Arguments.of(
            "atual 5 com 3 dias de espera > 10m -> 10", 5, tresDiasQuentes, OptionalInt.of(10)),
        Arguments.of("atual 10 no teto -> vazio", 10, tresDiasQuentes, OptionalInt.empty()),
        Arguments.of("atual 15 acima do teto -> vazio", 15, tresDiasQuentes, OptionalInt.empty()),
        Arguments.of("atual 2 -> sobe para 3", 2, tresDiasQuentes, OptionalInt.of(3)),
        Arguments.of(
            "um dia com espera de 9 min -> vazio",
            3,
            List.of(
                new DiaDeOperacao(D1, Duration.ofMinutes(11), 0.95, false),
                new DiaDeOperacao(D2, Duration.ofMinutes(9), 0.95, false),
                new DiaDeOperacao(D3, Duration.ofMinutes(11), 0.95, false)),
            OptionalInt.empty()),
        Arguments.of(
            "um dia com espera exatamente 10 min -> vazio",
            3,
            List.of(
                new DiaDeOperacao(D1, Duration.ofMinutes(11), 0.95, false),
                new DiaDeOperacao(D2, Duration.ofMinutes(10), 0.95, false),
                new DiaDeOperacao(D3, Duration.ofMinutes(11), 0.95, false)),
            OptionalInt.empty()),
        Arguments.of(
            "SLA 0.89 num dia -> vazio",
            3,
            List.of(
                new DiaDeOperacao(D1, Duration.ofMinutes(11), 0.95, false),
                new DiaDeOperacao(D2, Duration.ofMinutes(11), 0.89, false),
                new DiaDeOperacao(D3, Duration.ofMinutes(11), 0.95, false)),
            OptionalInt.empty()),
        Arguments.of(
            "urgente vencida num dia -> vazio",
            3,
            List.of(
                new DiaDeOperacao(D1, Duration.ofMinutes(11), 0.95, false),
                new DiaDeOperacao(D2, Duration.ofMinutes(11), 0.95, true),
                new DiaDeOperacao(D3, Duration.ofMinutes(11), 0.95, false)),
            OptionalInt.empty()),
        Arguments.of(
            "menos de 3 dias -> vazio",
            3,
            List.of(
                new DiaDeOperacao(D1, Duration.ofMinutes(11), 0.95, false),
                new DiaDeOperacao(D2, Duration.ofMinutes(11), 0.95, false)),
            OptionalInt.empty()));
  }
}
