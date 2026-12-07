package bipotheking.net.duora.nucleo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class IntervaloDeDiaTest {

  @Test
  void converteDiaDeSaoPauloParaIntervaloMeioAberto() {
    IntervaloDeDia intervalo = IntervaloDeDia.de(LocalDate.of(2026, 11, 22));

    assertThat(intervalo.dia()).isEqualTo(LocalDate.of(2026, 11, 22));
    assertThat(intervalo.inicio()).isEqualTo(Instant.parse("2026-11-22T03:00:00Z"));
    assertThat(intervalo.fim()).isEqualTo(Instant.parse("2026-11-23T03:00:00Z"));
  }

  @Test
  void recusaInicioIgualOuMaiorQueFim() {
    Instant instante = Instant.parse("2026-11-22T03:00:00Z");

    assertThatThrownBy(() -> new IntervaloDeDia(LocalDate.of(2026, 11, 22), instante, instante))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
