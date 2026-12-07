package bipotheking.net.duora.piloto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import bipotheking.net.duora.conexao.ContagemDeConexoes;
import bipotheking.net.duora.conexao.EstatisticasDeConexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTesteDoAmbiente;
import bipotheking.net.duora.conta.EstatisticasDeContas;
import bipotheking.net.duora.encontro.ContagemDeEncontros;
import bipotheking.net.duora.encontro.EstatisticasDeEncontros;
import bipotheking.net.duora.moderacao.ContagemDeModeracao;
import bipotheking.net.duora.moderacao.EstatisticasDeModeracao;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.piloto.dominio.NomesDeMetricas;
import bipotheking.net.duora.piloto.dominio.RepositorioDeMetricas;
import bipotheking.net.duora.piloto.dominio.RespostaDeFeedback;
import bipotheking.net.duora.sala.EsperaAtualDaFila;
import bipotheking.net.duora.sala.EstatisticasDaFila;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MetricasDoPilotoTest {

  private static final LocalDate DIA = LocalDate.of(2026, 11, 21);

  @Test
  void somaAsPortasComOs22NomesExatos() {
    Set<ContaId> teste = Set.of(new ContaId(UUID.randomUUID()));
    IntervaloDeDia intervalo = IntervaloDeDia.de(DIA);

    EstatisticasDeEncontros encontros =
        (d, exc) -> {
          assertThat(d).isEqualTo(intervalo);
          assertThat(exc).isEqualTo(teste);
          return new ContagemDeEncontros(10, 4, 12, 8, 3);
        };
    EstatisticasDeConexoes conexoes = (_, _) -> new ContagemDeConexoes(11, 7, 5);
    EstatisticasDeModeracao moderacao =
        (_, _) ->
            new ContagemDeModeracao(
                Map.of(
                    MotivoDenuncia.PARECE_MENOR, 1,
                    MotivoDenuncia.IMAGEM_SENSIVEL, 2,
                    MotivoDenuncia.ASSEDIO, 3,
                    MotivoDenuncia.SPAM_OU_GOLPE, 4,
                    MotivoDenuncia.OUTRO, 5),
                2,
                9,
                8,
                false);
    EstatisticasDeContas contas = (_, _) -> 15;
    EstatisticasDaFila fila =
        new EstatisticasDaFila() {
          @Override
          public EsperaAtualDaFila agora() {
            return new EsperaAtualDaFila(0, Optional.empty());
          }

          @Override
          public long esperaMaximaPorVagaSegundos(IntervaloDeDia d) {
            return 720L;
          }
        };
    Feedbacks feedbacks = mock(Feedbacks.class);
    when(feedbacks.contarPorDia(intervalo, teste))
        .thenReturn(
            Map.of(
                RespostaDeFeedback.SIM, 6L,
                RespostaDeFeedback.TALVEZ, 2L,
                RespostaDeFeedback.NAO, 1L));
    ContasDeTesteDoAmbiente contasDeTeste = () -> teste;
    RepositorioDeMetricas repositorio = mock(RepositorioDeMetricas.class);
    Clock relogio = Clock.fixed(Instant.parse("2026-11-22T07:15:00Z"), ZoneOffset.UTC);

    MetricasDoPiloto metricas =
        new MetricasDoPiloto(
            encontros,
            conexoes,
            moderacao,
            contas,
            fila,
            feedbacks,
            contasDeTeste,
            repositorio,
            relogio);

    Map<String, Long> resultado = metricas.calcular(intervalo);

    assertThat(resultado.keySet()).containsExactlyInAnyOrderElementsOf(NomesDeMetricas.TODOS);
    assertThat(resultado)
        .containsEntry("encontros_publicos", 10L)
        .containsEntry("encontros_privados", 4L)
        .containsEntry("encontros_concluidos", 12L)
        .containsEntry("estreantes", 8L)
        .containsEntry("retornaram_14d", 3L)
        .containsEntry("decisoes_completas", 11L)
        .containsEntry("sim_mutuo", 7L)
        .containsEntry("conversas_iniciadas", 5L)
        .containsEntry("denuncias", 15L)
        .containsEntry("denuncias_parece_menor", 1L)
        .containsEntry("denuncias_imagem_sensivel", 2L)
        .containsEntry("denuncias_assedio", 3L)
        .containsEntry("denuncias_spam_ou_golpe", 4L)
        .containsEntry("denuncias_outro", 5L)
        .containsEntry("banimentos", 2L)
        .containsEntry("denuncias_resolvidas", 9L)
        .containsEntry("denuncias_no_prazo", 8L)
        .containsEntry("contas_novas", 15L)
        .containsEntry("feedback_sim", 6L)
        .containsEntry("feedback_talvez", 2L)
        .containsEntry("feedback_nao", 1L)
        .containsEntry("espera_vaga_max_segundos", 720L);
  }

  @Test
  void intervaloDe91DiasOuInvertidoRecebe422() {
    MetricasDoPiloto metricas =
        new MetricasDoPiloto(
            mock(EstatisticasDeEncontros.class),
            mock(EstatisticasDeConexoes.class),
            mock(EstatisticasDeModeracao.class),
            mock(EstatisticasDeContas.class),
            mock(EstatisticasDaFila.class),
            mock(Feedbacks.class),
            Set::of,
            mock(RepositorioDeMetricas.class),
            Clock.fixed(Instant.parse("2026-11-22T07:15:00Z"), ZoneOffset.UTC));

    assertThatThrownBy(() -> metricas.ler(DIA.minusDays(90), DIA))
        .isInstanceOf(ErroDeNegocio.class)
        .extracting(erro -> ((ErroDeNegocio) erro).codigo())
        .isEqualTo(CodigoPiloto.INTERVALO_INVALIDO);

    assertThatThrownBy(() -> metricas.ler(DIA.plusDays(1), DIA))
        .isInstanceOf(ErroDeNegocio.class)
        .extracting(erro -> ((ErroDeNegocio) erro).codigo())
        .isEqualTo(CodigoPiloto.INTERVALO_INVALIDO);

    assertThat(metricas.ler(DIA.minusDays(89), DIA)).isEmpty();
  }
}
