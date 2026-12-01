package bipotheking.net.duora.sala.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;

class EsperaTest {

  private static final Instant ENTROU = Instant.parse("2026-11-22T12:41:07.123456Z");

  @Test
  void saidaAntesDaEntradaViraEsperaZero() {
    Espera espera = Espera.concluida(ENTROU, ENTROU.minusMillis(3), false);

    assertThat(Duration.between(espera.entrouEm(), espera.saiuEm())).isZero();
  }

  @Test
  void saidaGravadaNaoTemMinutoNemSegundo() {
    Espera espera = Espera.concluida(ENTROU, ENTROU.plus(Duration.ofMinutes(9)), true);

    assertThat(espera.saiuEm()).isEqualTo(Instant.parse("2026-11-22T12:00:00Z"));
    assertThat(espera.saiuEm().truncatedTo(ChronoUnit.HOURS)).isEqualTo(espera.saiuEm());
  }

  @Test
  void duracaoGravadaEARealArredondadaA30Segundos() {
    Espera curta = Espera.concluida(ENTROU, ENTROU.plusSeconds(4 * 60 + 14), true);
    Espera longa = Espera.concluida(ENTROU, ENTROU.plusSeconds(4 * 60 + 15), true);

    assertThat(Duration.between(curta.entrouEm(), curta.saiuEm())).isEqualTo(Duration.ofMinutes(4));
    assertThat(Duration.between(longa.entrouEm(), longa.saiuEm()))
        .isEqualTo(Duration.ofSeconds(4 * 60 + 30));
  }
}
