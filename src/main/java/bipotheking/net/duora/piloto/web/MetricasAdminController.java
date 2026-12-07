package bipotheking.net.duora.piloto.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.piloto.ConfiguracaoDoPiloto;
import bipotheking.net.duora.piloto.LinhaDeMetricas;
import bipotheking.net.duora.piloto.MetricasDoPiloto;
import bipotheking.net.duora.piloto.TotaisDoPiloto;
import bipotheking.net.duora.piloto.dominio.Avaliacao;
import bipotheking.net.duora.piloto.dominio.CriterioDeSucesso;
import bipotheking.net.duora.piloto.dominio.DiaDeOperacao;
import bipotheking.net.duora.piloto.dominio.LimiaresDoCriterio;
import bipotheking.net.duora.piloto.dominio.NomesDeMetricas;
import bipotheking.net.duora.piloto.dominio.RecomendacaoDeCapacidade;
import bipotheking.net.duora.piloto.dominio.Totais;
import bipotheking.net.duora.web.CodigoWeb;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Painel administrativo de métricas diárias do piloto, critério de sucesso e capacidade. */
@RestController
@RequestMapping("/api/admin/metricas")
class MetricasAdminController {

  private static final int DIAS_PADRAO = 30;
  private static final int JANELA_RECOMENDACAO = 3;

  private final MetricasDoPiloto metricas;
  private final TotaisDoPiloto totaisDoPiloto;
  private final ConfiguracaoDoPiloto configuracao;
  private final LimiaresDoCriterio limiares;
  private final Clock relogio;
  private final Duration esperaLimiteCapacidade;
  private final double slaMinimoCapacidade;

  MetricasAdminController(
      MetricasDoPiloto metricas,
      TotaisDoPiloto totaisDoPiloto,
      ConfiguracaoDoPiloto configuracao,
      LimiaresDoCriterio limiares,
      Clock relogio,
      @Value("${duora.piloto.capacidade.espera-minutos:10}") long esperaMinutosCapacidade,
      @Value("${duora.piloto.capacidade.sla-minimo:0.90}") double slaMinimoCapacidade) {
    this.metricas = Objects.requireNonNull(metricas, "metricas");
    this.totaisDoPiloto = Objects.requireNonNull(totaisDoPiloto, "totaisDoPiloto");
    this.configuracao = Objects.requireNonNull(configuracao, "configuracao");
    this.limiares = Objects.requireNonNull(limiares, "limiares");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
    this.esperaLimiteCapacidade = Duration.ofMinutes(esperaMinutosCapacidade);
    this.slaMinimoCapacidade = slaMinimoCapacidade;
  }

  record RespostaDeMetricas(
      List<LinhaDeMetricas> dias,
      LinhaDeMetricas hoje,
      Map<String, Long> totais,
      Avaliacao avaliacao,
      @Nullable Integer recomendacaoDeCapacidade) {}

  @GetMapping
  RespostaDeMetricas consultar(
      @RequestParam(name = "de", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          @Nullable LocalDate de,
      @RequestParam(name = "ate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          @Nullable LocalDate ate,
      @ContaAtual ContaId admin) {
    LocalDate hojeData = relogio.instant().atZone(IntervaloDeDia.FUSO).toLocalDate();
    if (de == null && ate == null) {
      ate = hojeData;
      de = hojeData.minusDays(DIAS_PADRAO - 1);
    } else if (de == null || ate == null) {
      throw new ErroDeNegocio(
          CodigoWeb.REQUISICAO_INVALIDA, "Informe as datas de início (de) e fim (ate).");
    }

    List<LinhaDeMetricas> diasPersistidos = metricas.ler(de, ate);
    List<LinhaDeMetricas> diasFechados =
        diasPersistidos.stream().filter(linha -> !linha.dia().equals(hojeData)).toList();

    LinhaDeMetricas hoje =
        new LinhaDeMetricas(hojeData, metricas.calcular(IntervaloDeDia.de(hojeData)));

    List<LinhaDeMetricas> paraTotaisConsulta = new ArrayList<>(diasFechados);
    if (!hojeData.isBefore(de) && !hojeData.isAfter(ate)) {
      paraTotaisConsulta.add(hoje);
    }
    Map<String, Long> totaisConsulta = TotaisDoPiloto.somarLinhas(paraTotaisConsulta);

    LocalDate inicioPiloto = metricas.primeiroDia().orElse(hojeData);
    Totais totaisAcumulados = totaisDoPiloto.desde(inicioPiloto);
    if (metricas.ler(hojeData, hojeData).isEmpty()) {
      totaisAcumulados = somar(totaisAcumulados, TotaisDoPiloto.deMapa(hoje.valores()));
    }
    Avaliacao avaliacao =
        CriterioDeSucesso.avaliar(totaisAcumulados, limiares, inicioPiloto, hojeData);

    Integer recomendacao = recomendarCapacidade(hojeData);
    return new RespostaDeMetricas(diasFechados, hoje, totaisConsulta, avaliacao, recomendacao);
  }

  private @Nullable Integer recomendarCapacidade(LocalDate hojeData) {
    List<LinhaDeMetricas> ultimos =
        metricas.ler(hojeData.minusDays(JANELA_RECOMENDACAO), hojeData.minusDays(1));
    if (ultimos.size() < JANELA_RECOMENDACAO) {
      return null;
    }
    List<DiaDeOperacao> operacao = new ArrayList<>(JANELA_RECOMENDACAO);
    for (LinhaDeMetricas linha : ultimos) {
      Map<String, Long> v = linha.valores();
      Duration espera =
          Duration.ofSeconds(v.getOrDefault(NomesDeMetricas.ESPERA_VAGA_MAX_SEGUNDOS, 0L));
      long resolvidas = v.getOrDefault(NomesDeMetricas.DENUNCIAS_RESOLVIDAS, 0L);
      long noPrazo = v.getOrDefault(NomesDeMetricas.DENUNCIAS_NO_PRAZO, 0L);
      double sla = resolvidas == 0 ? 1.0 : (double) noPrazo / resolvidas;
      boolean urgenteVencida =
          espera.compareTo(esperaLimiteCapacidade) > 0
              && sla >= slaMinimoCapacidade
              && metricas.urgenteVencida(linha.dia());
      operacao.add(new DiaDeOperacao(linha.dia(), espera, sla, urgenteVencida));
    }
    OptionalInt sugerida =
        RecomendacaoDeCapacidade.recomendar(
            configuracao.maximo(), operacao, esperaLimiteCapacidade, slaMinimoCapacidade);
    return sugerida.isPresent() ? sugerida.getAsInt() : null;
  }

  private static Totais somar(Totais a, Totais b) {
    return new Totais(
        a.encontrosConcluidos() + b.encontrosConcluidos(),
        a.estreantes() + b.estreantes(),
        a.retornaram14d() + b.retornaram14d(),
        a.feedbackSim() + b.feedbackSim(),
        a.feedbackTalvez() + b.feedbackTalvez(),
        a.feedbackNao() + b.feedbackNao(),
        a.denuncias() + b.denuncias(),
        a.denunciasResolvidas() + b.denunciasResolvidas(),
        a.denunciasNoPrazo() + b.denunciasNoPrazo());
  }
}
