package bipotheking.net.duora.piloto.dominio;

import bipotheking.net.duora.piloto.dominio.Avaliacao.Resultado;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Avalia se o piloto já tem amostra mínima e se validou desejo, retorno e guarda-corpos. */
public final class CriterioDeSucesso {

  static final String SUGESTAO_AMOSTRA_INSUFICIENTE = "Aguardar amostra mínima";
  static final String SUGESTAO_VALIDADO = "Ampliar o piloto";
  static final String SUGESTAO_PARCIAL = "Ajustar o que ficou abaixo e medir de novo";
  static final String SUGESTAO_NAO_VALIDADO = "Ajustar a experiência ou testar novos cenários";

  static final String ALERTA_DENUNCIAS = "Denúncias confirmadas acima de 5% dos encontros";
  static final String ALERTA_SLA = "SLA abaixo de 90%";

  private CriterioDeSucesso() {}

  public static Avaliacao avaliar(
      Totais totais, LimiaresDoCriterio limiares, LocalDate inicio, LocalDate hoje) {
    Objects.requireNonNull(totais, "totais");
    Objects.requireNonNull(limiares, "limiares");
    Objects.requireNonNull(inicio, "inicio");
    Objects.requireNonNull(hoje, "hoje");

    long semanasDecorridas = hoje.isBefore(inicio) ? 0L : ChronoUnit.WEEKS.between(inicio, hoje);
    long respostas = totais.respostasFeedback();
    int encontrosFaltantes = saturado(limiares.encontrosMinimos() - totais.encontrosConcluidos());
    int respostasFaltantes = saturado(limiares.respostasMinimas() - respostas);

    List<String> alertas = alertas(totais, limiares);
    if (semanasDecorridas < limiares.semanas()
        || totais.encontrosConcluidos() < limiares.encontrosMinimos()
        || respostas < limiares.respostasMinimas()) {
      return new Avaliacao(
          Resultado.AMOSTRA_INSUFICIENTE,
          SUGESTAO_AMOSTRA_INSUFICIENTE,
          alertas,
          encontrosFaltantes,
          respostasFaltantes,
          semanasDecorridas);
    }

    double taxaDesejo = respostas == 0 ? 0.0 : (double) totais.feedbackSim() / respostas;
    double taxaRetorno =
        totais.estreantes() == 0 ? 0.0 : (double) totais.retornaram14d() / totais.estreantes();
    boolean passouDesejo = taxaDesejo >= limiares.desejo();
    boolean passouRetorno = taxaRetorno >= limiares.retorno();

    if (passouDesejo && passouRetorno) {
      return new Avaliacao(
          Resultado.VALIDADO,
          SUGESTAO_VALIDADO,
          alertas,
          encontrosFaltantes,
          respostasFaltantes,
          semanasDecorridas);
    }
    if (passouDesejo || passouRetorno) {
      return new Avaliacao(
          Resultado.PARCIAL,
          SUGESTAO_PARCIAL,
          alertas,
          encontrosFaltantes,
          respostasFaltantes,
          semanasDecorridas);
    }
    return new Avaliacao(
        Resultado.NAO_VALIDADO,
        SUGESTAO_NAO_VALIDADO,
        alertas,
        encontrosFaltantes,
        respostasFaltantes,
        semanasDecorridas);
  }

  private static List<String> alertas(Totais totais, LimiaresDoCriterio limiares) {
    List<String> lista = new ArrayList<>();
    if (totais.encontrosConcluidos() > 0
        && totais.denuncias() > limiares.denunciasMaximo() * totais.encontrosConcluidos()) {
      lista.add(ALERTA_DENUNCIAS);
    }
    if (totais.denunciasResolvidas() > 0
        && ((double) totais.denunciasNoPrazo() / totais.denunciasResolvidas())
            < limiares.slaMinimo()) {
      lista.add(ALERTA_SLA);
    }
    return lista;
  }

  private static int saturado(long faltante) {
    if (faltante <= 0) {
      return 0;
    }
    return (int) Math.min(Integer.MAX_VALUE, faltante);
  }
}
