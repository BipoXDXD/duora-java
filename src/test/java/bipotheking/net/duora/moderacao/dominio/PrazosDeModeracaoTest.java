package bipotheking.net.duora.moderacao.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.moderacao.MotivoDenuncia;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class PrazosDeModeracaoTest {

  private static final PrazosDeModeracao PRAZOS =
      new PrazosDeModeracao(Duration.ofHours(12), Duration.ofHours(24), Duration.ofHours(48));
  private static final Instant BASE = Instant.parse("2026-11-22T10:00:00Z");

  @ParameterizedTest
  @MethodSource("casosDeSeveridadeEPrazo")
  void calculaSeveridadeEPrazoCorretos(
      MotivoDenuncia motivo,
      OrigemDenuncia origem,
      Severidade severidadeEsperada,
      Instant prazoEsperado) {
    Severidade severidade = Severidade.de(motivo, origem);
    assertThat(severidade).isEqualTo(severidadeEsperada);
    assertThat(PRAZOS.prazo(severidade, BASE)).isEqualTo(prazoEsperado);
  }

  static Stream<Arguments> casosDeSeveridadeEPrazo() {
    return Stream.of(
        Arguments.of(
            MotivoDenuncia.PARECE_MENOR,
            OrigemDenuncia.PESSOA,
            Severidade.P0,
            Instant.parse("2026-11-22T22:00:00Z")),
        Arguments.of(
            MotivoDenuncia.IMAGEM_SENSIVEL,
            OrigemDenuncia.PESSOA,
            Severidade.P1,
            Instant.parse("2026-11-23T10:00:00Z")),
        Arguments.of(
            MotivoDenuncia.ASSEDIO,
            OrigemDenuncia.PESSOA,
            Severidade.P1,
            Instant.parse("2026-11-23T10:00:00Z")),
        Arguments.of(
            MotivoDenuncia.IMAGEM_SENSIVEL,
            OrigemDenuncia.TRIAGEM,
            Severidade.P1,
            Instant.parse("2026-11-23T10:00:00Z")),
        Arguments.of(
            MotivoDenuncia.OUTRO,
            OrigemDenuncia.TRIAGEM,
            Severidade.P1,
            Instant.parse("2026-11-23T10:00:00Z")),
        Arguments.of(
            MotivoDenuncia.SPAM_OU_GOLPE,
            OrigemDenuncia.PESSOA,
            Severidade.P2,
            Instant.parse("2026-11-24T10:00:00Z")),
        Arguments.of(
            MotivoDenuncia.OUTRO,
            OrigemDenuncia.PESSOA,
            Severidade.P2,
            Instant.parse("2026-11-24T10:00:00Z")));
  }

  @Test
  void fotoERecursoEAtalhosDeDenunciaPublica() {
    assertThat(PRAZOS.prazoDaFoto(BASE)).isEqualTo(Instant.parse("2026-11-23T10:00:00Z"));
    assertThat(PRAZOS.prazoDoRecurso(BASE)).isEqualTo(Instant.parse("2026-11-24T10:00:00Z"));
    assertThat(Severidade.daDenunciaPublica("ABUSO_INFANTIL")).isEqualTo(Severidade.P0);
    assertThat(Severidade.daDenunciaPublica("PARECE_MENOR")).isEqualTo(Severidade.P0);
    assertThat(Severidade.daDenunciaPublica("IMAGEM_INTIMA")).isEqualTo(Severidade.P1);
    assertThat(Severidade.daDenunciaPublica("ASSEDIO")).isEqualTo(Severidade.P1);
    assertThat(Severidade.daDenunciaPublica("GOLPE")).isEqualTo(Severidade.P2);
    assertThat(Severidade.daDenunciaPublica("OUTRO")).isEqualTo(Severidade.P2);
  }

  @Test
  void vencidaSoDepoisDoPrazoExato() {
    Instant prazo = PRAZOS.prazo(Severidade.P0, BASE);
    assertThat(PRAZOS.vencida(prazo, prazo)).isFalse();
    assertThat(PRAZOS.vencida(prazo, prazo.plusSeconds(1))).isTrue();
  }

  @Test
  void recusaPrazosNaoPositivos() {
    assertThatThrownBy(
            () -> new PrazosDeModeracao(Duration.ZERO, Duration.ofHours(24), Duration.ofHours(48)))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
