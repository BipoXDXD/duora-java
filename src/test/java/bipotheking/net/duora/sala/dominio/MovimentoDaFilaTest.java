package bipotheking.net.duora.sala.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class MovimentoDaFilaTest {

  private static final Instant AGORA = Instant.parse("2026-11-22T12:00:00Z");
  private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

  @Test
  void medianaDasPareadasArredondaParaCima() {
    List<Espera> impar = pareadas(2, 3, 4, 7, 9);
    List<Espera> par = pareadas(1, 2, 2, 3, 3, 4);

    assertThat(calcular(impar).esperaTipicaMinutos()).hasValue(4);
    // Mediana de 2 e 3 minutos: 2,5 → 3.
    assertThat(calcular(par).esperaTipicaMinutos()).hasValue(3);
  }

  @Test
  void quatroAmostrasNaoBastam() {
    assertThat(calcular(pareadas(2, 3, 4, 7)).esperaTipicaMinutos()).isEmpty();
  }

  @Test
  void desistenciasNaoEntramNaMediana() {
    List<Espera> esperas = new ArrayList<>(pareadas(2, 3, 4, 7));
    esperas.add(espera(AGORA.minus(Duration.ofMinutes(50)), AGORA, false));

    assertThat(calcular(esperas).esperaTipicaMinutos()).isEmpty();
  }

  @Test
  void esperaDeOntemNaoConta() {
    List<Espera> esperas = new ArrayList<>(pareadas(2, 3, 4, 7));
    Instant ontem = AGORA.minus(Duration.ofHours(24)).minusSeconds(1);
    esperas.add(espera(ontem.minus(Duration.ofMinutes(5)), ontem, true));

    assertThat(calcular(esperas).esperaTipicaMinutos()).isEmpty();
  }

  @Test
  void horasDePicoNoFusoDeSaoPaulo() {
    // 22:30Z é 19:30 em São Paulo (UTC-3, sem horário de verão).
    List<Espera> esperas = entradasAs("2026-11-21T22:30:00Z", 20);

    assertThat(calcular(esperas).horasDePico()).containsExactly(19);
  }

  @Test
  void picosContamAHoraGravadaDaSaida() {
    // Gravada, a saída é a hora cheia e a entrada recua a espera: 21:58Z a 22:00Z conta às 19 h.
    Instant saiuEm = Instant.parse("2026-11-21T22:00:00Z");
    List<Espera> esperas =
        IntStream.range(0, 20)
            .mapToObj(_ -> espera(saiuEm.minus(Duration.ofMinutes(2)), saiuEm, false))
            .toList();

    assertThat(calcular(esperas).horasDePico()).containsExactly(19);
  }

  @Test
  void empateVaiParaAHoraMenor() {
    List<Espera> esperas = new ArrayList<>();
    esperas.addAll(entradasAs("2026-11-21T23:10:00Z", 5)); // 20 h
    esperas.addAll(entradasAs("2026-11-21T13:10:00Z", 5)); // 10 h
    esperas.addAll(entradasAs("2026-11-21T21:10:00Z", 5)); // 18 h
    esperas.addAll(entradasAs("2026-11-21T11:10:00Z", 5)); // 8 h

    assertThat(calcular(esperas).horasDePico()).containsExactly(8, 10, 18);
  }

  @Test
  void dezenoveEntradasNaoBastam() {
    assertThat(calcular(entradasAs("2026-11-21T22:30:00Z", 19)).horasDePico()).isEmpty();
  }

  private static Movimento calcular(List<Espera> esperas) {
    return MovimentoDaFila.calcular(esperas, AGORA, SAO_PAULO);
  }

  /** Pareadas que terminaram há 1 hora, com as esperas dadas em minutos. */
  private static List<Espera> pareadas(int... minutos) {
    Instant saiuEm = AGORA.minus(Duration.ofHours(1));
    return IntStream.of(minutos)
        .mapToObj(m -> espera(saiuEm.minus(Duration.ofMinutes(m)), saiuEm, true))
        .toList();
  }

  /** {@code quantas} desistências que entraram no instante dado e saíram 1 minuto depois. */
  private static List<Espera> entradasAs(String instante, int quantas) {
    Instant entrouEm = Instant.parse(instante);
    return IntStream.range(0, quantas)
        .mapToObj(_ -> espera(entrouEm, entrouEm.plus(Duration.ofMinutes(1)), false))
        .toList();
  }

  private static Espera espera(Instant entrouEm, Instant saiuEm, boolean pareada) {
    return new Espera(entrouEm, saiuEm, pareada);
  }
}
