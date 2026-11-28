package bipotheking.net.duora.sala.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class EsperaTest {

  private static final Instant ENTROU = Instant.parse("2026-11-22T12:00:00Z");

  @Test
  void saidaAntesDaEntradaViraEsperaZero() {
    Espera espera = Espera.concluida(ENTROU, ENTROU.minusMillis(3), false);

    assertThat(espera.saiuEm()).isEqualTo(ENTROU);
  }
}
