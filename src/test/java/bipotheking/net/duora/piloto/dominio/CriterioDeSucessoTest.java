package bipotheking.net.duora.piloto.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.piloto.dominio.Avaliacao.Resultado;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class CriterioDeSucessoTest {

  private static final LocalDate INICIO = LocalDate.of(2026, 11, 1);
  private static final LocalDate QUATRO_SEMANAS = INICIO.plusWeeks(4);
  private static final LimiaresDoCriterio PADRAO = LimiaresDoCriterio.padrao();

  @ParameterizedTest(name = "{0}")
  @MethodSource("casosDeAvaliacao")
  void avaliaCriterioEAmostraComValoresExatos(
      String descricao,
      Totais totais,
      LocalDate hoje,
      Resultado esperado,
      String sugestaoEsperada,
      List<String> alertasEsperados,
      int encontrosFaltantes,
      int respostasFaltantes,
      long semanasEsperadas) {
    Avaliacao avaliacao = CriterioDeSucesso.avaliar(totais, PADRAO, INICIO, hoje);

    assertThat(avaliacao.resultado()).isEqualTo(esperado);
    assertThat(avaliacao.sugestao()).isEqualTo(sugestaoEsperada);
    assertThat(avaliacao.alertas()).containsExactlyElementsOf(alertasEsperados);
    assertThat(avaliacao.encontrosFaltantes()).isEqualTo(encontrosFaltantes);
    assertThat(avaliacao.respostasFaltantes()).isEqualTo(respostasFaltantes);
    assertThat(avaliacao.semanasDecorridas()).isEqualTo(semanasEsperadas);
  }

  static Stream<Arguments> casosDeAvaliacao() {
    return Stream.of(
        Arguments.of(
            "39 concluídos -> amostra insuficiente",
            new Totais(39, 10, 5, 24, 3, 3, 0, 0, 0),
            QUATRO_SEMANAS,
            Resultado.AMOSTRA_INSUFICIENTE,
            "Aguardar amostra mínima",
            List.of(),
            1,
            0,
            4L),
        Arguments.of(
            "29 respostas -> amostra insuficiente",
            new Totais(40, 10, 5, 20, 5, 4, 0, 0, 0),
            QUATRO_SEMANAS,
            Resultado.AMOSTRA_INSUFICIENTE,
            "Aguardar amostra mínima",
            List.of(),
            0,
            1,
            4L),
        Arguments.of(
            "3 semanas -> amostra insuficiente",
            new Totais(50, 20, 10, 30, 5, 5, 0, 0, 0),
            INICIO.plusWeeks(3),
            Resultado.AMOSTRA_INSUFICIENTE,
            "Aguardar amostra mínima",
            List.of(),
            0,
            0,
            3L),
        Arguments.of(
            "desejo 0.60 e retorno 0.30 exatos -> VALIDADO",
            new Totais(40, 10, 3, 18, 6, 6, 2, 10, 9),
            QUATRO_SEMANAS,
            Resultado.VALIDADO,
            "Ampliar o piloto",
            List.of(),
            0,
            0,
            4L),
        Arguments.of(
            "desejo 0.59 e retorno 0.30 -> PARCIAL",
            new Totais(100, 10, 3, 59, 20, 21, 0, 0, 0),
            QUATRO_SEMANAS,
            Resultado.PARCIAL,
            "Ajustar o que ficou abaixo e medir de novo",
            List.of(),
            0,
            0,
            4L),
        Arguments.of(
            "desejo 0.60 e retorno 0.29 -> PARCIAL",
            new Totais(100, 100, 29, 18, 6, 6, 0, 0, 0),
            QUATRO_SEMANAS,
            Resultado.PARCIAL,
            "Ajustar o que ficou abaixo e medir de novo",
            List.of(),
            0,
            0,
            4L),
        Arguments.of(
            "desejo 0.50 e retorno 0.20 -> NAO_VALIDADO",
            new Totais(40, 10, 2, 15, 5, 10, 0, 0, 0),
            QUATRO_SEMANAS,
            Resultado.NAO_VALIDADO,
            "Ajustar a experiência ou testar novos cenários",
            List.of(),
            0,
            0,
            4L),
        Arguments.of(
            "denúncias 6% e SLA 89% com VALIDADO -> mantém VALIDADO e emite dois alertas",
            new Totais(100, 10, 5, 21, 5, 4, 6, 100, 89),
            QUATRO_SEMANAS,
            Resultado.VALIDADO,
            "Ampliar o piloto",
            List.of("Denúncias confirmadas acima de 5% dos encontros", "SLA abaixo de 90%"),
            0,
            0,
            4L));
  }

  @Test
  void denominadoresZeroNaoLancamExcecao() {
    Totais zerados = new Totais(0, 0, 0, 0, 0, 0, 0, 0, 0);

    Avaliacao inicio = CriterioDeSucesso.avaliar(zerados, PADRAO, INICIO, INICIO);
    assertThat(inicio.resultado()).isEqualTo(Resultado.AMOSTRA_INSUFICIENTE);
    assertThat(inicio.alertas()).isEmpty();

    LimiaresDoCriterio semAmostra = new LimiaresDoCriterio(0, 0, 0, 0.60, 0.30, 0.05, 0.90);
    Avaliacao semDenominadores = CriterioDeSucesso.avaliar(zerados, semAmostra, INICIO, INICIO);
    assertThat(semDenominadores.resultado()).isEqualTo(Resultado.NAO_VALIDADO);
    assertThat(semDenominadores.alertas()).isEmpty();
  }
}
