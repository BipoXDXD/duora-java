package bipotheking.net.duora.encontro.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.encontro.LimitesDoEncontro;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoConvidado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoPresenca;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.EmAndamento;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.Encerrado;
import bipotheking.net.duora.game.Assento;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class RegrasDoEncontroTest {
  private static final Instant INICIO = Instant.parse("2026-12-01T12:00:00Z");
  private static final LimitesDoEncontro PADRAO = LimitesDoEncontro.PADRAO;

  @Test
  void terminaEm30MinDepoisDoInicio() {
    var fase = new EmAndamento(INICIO, Optional.empty());
    assertThat(RegrasDoEncontro.terminaEm(fase, PADRAO))
        .contains(Instant.parse("2026-12-01T12:30:00Z"));
  }

  @ParameterizedTest
  @MethodSource("fasesSemInicio")
  void semInicioNaoHaTermino(FaseDoEncontro fase) {
    assertThat(RegrasDoEncontro.terminaEm(fase, PADRAO)).isEmpty();
  }

  @ParameterizedTest
  @EnumSource(MotivoEncerramento.class)
  void encerradoNaoTemNovoTerminoNemEmiteAviso(MotivoEncerramento motivo) {
    var fase = new Encerrado(motivo, INICIO.plusSeconds(600), Optional.of(Assento.A));
    assertThat(RegrasDoEncontro.terminaEm(fase, PADRAO)).isEmpty();
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(1560), PADRAO)).isFalse();
  }

  @Test
  void duracaoVemDosLimitesRecebidos() {
    var fase = new EmAndamento(INICIO, Optional.empty());
    assertThat(RegrasDoEncontro.terminaEm(fase, limitesDeDuasHoras()))
        .contains(Instant.parse("2026-12-01T14:00:00Z"));
  }

  @Test
  void pedidoDeEncerrarNaoRenovaOTempo() {
    var pedido = new PedidoDeEncerrar(Assento.B, INICIO.plusSeconds(1200));
    var fase = new EmAndamento(INICIO, Optional.of(pedido));
    assertThat(RegrasDoEncontro.terminaEm(fase, PADRAO))
        .contains(Instant.parse("2026-12-01T12:30:00Z"));
  }

  @ParameterizedTest
  @MethodSource("bordasDoAviso")
  void avisoFinalRespeitaOIntervaloDosCincoMinutos(Instant agora, boolean esperado) {
    var fase = new EmAndamento(INICIO, Optional.empty());
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, agora, PADRAO)).isEqualTo(esperado);
  }

  @Test
  void avisoUsaDuracaoEAvisoDosLimitesRecebidos() {
    var fase = new EmAndamento(INICIO, Optional.empty());
    LimitesDoEncontro limites = limitesDeDuasHoras();
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(6779), limites)).isFalse();
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(6780), limites)).isTrue();
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(7200), limites)).isFalse();
  }

  @ParameterizedTest
  @MethodSource("fasesSemInicio")
  void faseSemInicioNaoEmiteAviso(FaseDoEncontro fase) {
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(1560), PADRAO)).isFalse();
  }

  private static Stream<FaseDoEncontro> fasesSemInicio() {
    return Stream.of(
        new AguardandoConvidado(INICIO),
        new AguardandoPresenca(INICIO, Set.of()),
        new AguardandoPresenca(INICIO, Set.of(Assento.A)),
        new AguardandoPresenca(INICIO, Set.of(Assento.A, Assento.B)));
  }

  private static Stream<Arguments> bordasDoAviso() {
    return Stream.of(
        Arguments.of(INICIO.minusNanos(1), false),
        Arguments.of(INICIO, false),
        Arguments.of(INICIO.plusSeconds(1499), false),
        Arguments.of(INICIO.plusSeconds(1500).minusNanos(1), false),
        Arguments.of(INICIO.plusSeconds(1500), true),
        Arguments.of(INICIO.plusSeconds(1799), true),
        Arguments.of(INICIO.plusSeconds(1800).minusNanos(1), true),
        Arguments.of(INICIO.plusSeconds(1800), false),
        Arguments.of(INICIO.plusSeconds(1800).plusNanos(1), false));
  }

  private static LimitesDoEncontro limitesDeDuasHoras() {
    return new LimitesDoEncontro(
        Duration.ofHours(2),
        Duration.ofMinutes(7),
        Duration.ofMinutes(30),
        Duration.ofSeconds(60),
        Duration.ofSeconds(15),
        Duration.ofMinutes(5));
  }
}
