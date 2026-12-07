package bipotheking.net.duora.piloto;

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
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.piloto.dominio.NomesDeMetricas;
import bipotheking.net.duora.piloto.dominio.RepositorioDeMetricas;
import bipotheking.net.duora.piloto.dominio.RespostaDeFeedback;
import bipotheking.net.duora.sala.EstatisticasDaFila;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consolida as estatísticas dos módulos donos por dia civil em {@code America/Sao_Paulo}, grava em
 * {@code metrica_diaria} e lê intervalos fechados para o painel administrativo.
 */
@Service
public class MetricasDoPiloto {

  public static final int MAXIMO_DIAS_CONSULTA = 90;

  private final EstatisticasDeEncontros encontros;
  private final EstatisticasDeConexoes conexoes;
  private final EstatisticasDeModeracao moderacao;
  private final EstatisticasDeContas contas;
  private final EstatisticasDaFila fila;
  private final Feedbacks feedbacks;
  private final ContasDeTesteDoAmbiente contasDeTeste;
  private final RepositorioDeMetricas repositorio;
  private final Clock relogio;

  MetricasDoPiloto(
      EstatisticasDeEncontros encontros,
      EstatisticasDeConexoes conexoes,
      EstatisticasDeModeracao moderacao,
      EstatisticasDeContas contas,
      EstatisticasDaFila fila,
      Feedbacks feedbacks,
      ContasDeTesteDoAmbiente contasDeTeste,
      RepositorioDeMetricas repositorio,
      Clock relogio) {
    this.encontros = Objects.requireNonNull(encontros, "encontros");
    this.conexoes = Objects.requireNonNull(conexoes, "conexoes");
    this.moderacao = Objects.requireNonNull(moderacao, "moderacao");
    this.contas = Objects.requireNonNull(contas, "contas");
    this.fila = Objects.requireNonNull(fila, "fila");
    this.feedbacks = Objects.requireNonNull(feedbacks, "feedbacks");
    this.contasDeTeste = Objects.requireNonNull(contasDeTeste, "contasDeTeste");
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  /** Calcula todas as 22 métricas para {@code dia}, excluindo contas de teste do ambiente. */
  @Transactional(readOnly = true)
  public Map<String, Long> calcular(IntervaloDeDia dia) {
    Objects.requireNonNull(dia, "dia");
    Set<ContaId> excluir = contasDeTeste.contasDeTeste();
    ContagemDeEncontros contagemEncontros = encontros.contar(dia, excluir);
    ContagemDeConexoes contagemConexoes = conexoes.contar(dia, excluir);
    ContagemDeModeracao contagemModeracao = moderacao.contar(dia, excluir);
    int contasNovas = contas.contasNovas(dia, excluir);
    Map<RespostaDeFeedback, Long> contagemFeedback = feedbacks.contarPorDia(dia, excluir);
    long esperaMaxSegundos = fila.esperaMaximaPorVagaSegundos(dia);

    long pareceMenor =
        contagemModeracao.denunciasPorMotivo().getOrDefault(MotivoDenuncia.PARECE_MENOR, 0);
    long imagemSensivel =
        contagemModeracao.denunciasPorMotivo().getOrDefault(MotivoDenuncia.IMAGEM_SENSIVEL, 0);
    long assedio = contagemModeracao.denunciasPorMotivo().getOrDefault(MotivoDenuncia.ASSEDIO, 0);
    long spamOuGolpe =
        contagemModeracao.denunciasPorMotivo().getOrDefault(MotivoDenuncia.SPAM_OU_GOLPE, 0);
    long outro = contagemModeracao.denunciasPorMotivo().getOrDefault(MotivoDenuncia.OUTRO, 0);
    long totalDenuncias = pareceMenor + imagemSensivel + assedio + spamOuGolpe + outro;

    Map<String, Long> valores = new LinkedHashMap<>();
    valores.put(NomesDeMetricas.ENCONTROS_PUBLICOS, (long) contagemEncontros.publicos());
    valores.put(NomesDeMetricas.ENCONTROS_PRIVADOS, (long) contagemEncontros.privados());
    valores.put(NomesDeMetricas.ENCONTROS_CONCLUIDOS, (long) contagemEncontros.concluidos());
    valores.put(NomesDeMetricas.ESTREANTES, (long) contagemEncontros.estreantes());
    valores.put(NomesDeMetricas.RETORNARAM_14D, (long) contagemEncontros.retornaram14d());
    valores.put(NomesDeMetricas.DECISOES_COMPLETAS, (long) contagemConexoes.decisoesCompletas());
    valores.put(NomesDeMetricas.SIM_MUTUO, (long) contagemConexoes.simMutuo());
    valores.put(NomesDeMetricas.CONVERSAS_INICIADAS, (long) contagemConexoes.conversasIniciadas());
    valores.put(NomesDeMetricas.DENUNCIAS, totalDenuncias);
    valores.put(NomesDeMetricas.DENUNCIAS_PARECE_MENOR, pareceMenor);
    valores.put(NomesDeMetricas.DENUNCIAS_IMAGEM_SENSIVEL, imagemSensivel);
    valores.put(NomesDeMetricas.DENUNCIAS_ASSEDIO, assedio);
    valores.put(NomesDeMetricas.DENUNCIAS_SPAM_OU_GOLPE, spamOuGolpe);
    valores.put(NomesDeMetricas.DENUNCIAS_OUTRO, outro);
    valores.put(NomesDeMetricas.BANIMENTOS, (long) contagemModeracao.banimentos());
    valores.put(NomesDeMetricas.DENUNCIAS_RESOLVIDAS, (long) contagemModeracao.resolvidas());
    valores.put(NomesDeMetricas.DENUNCIAS_NO_PRAZO, (long) contagemModeracao.noPrazo());
    valores.put(NomesDeMetricas.CONTAS_NOVAS, (long) contasNovas);
    valores.put(
        NomesDeMetricas.FEEDBACK_SIM, contagemFeedback.getOrDefault(RespostaDeFeedback.SIM, 0L));
    valores.put(
        NomesDeMetricas.FEEDBACK_TALVEZ,
        contagemFeedback.getOrDefault(RespostaDeFeedback.TALVEZ, 0L));
    valores.put(
        NomesDeMetricas.FEEDBACK_NAO, contagemFeedback.getOrDefault(RespostaDeFeedback.NAO, 0L));
    valores.put(NomesDeMetricas.ESPERA_VAGA_MAX_SEGUNDOS, esperaMaxSegundos);
    return Collections.unmodifiableMap(valores);
  }

  /**
   * Calcula e grava de forma idempotente todas as métricas de {@code dia} em {@code
   * metrica_diaria}.
   */
  @Transactional
  public void gravar(LocalDate dia) {
    Objects.requireNonNull(dia, "dia");
    Map<String, Long> valores = calcular(IntervaloDeDia.de(dia));
    repositorio.gravar(dia, valores, relogio.instant());
  }

  /** Lê as linhas persistidas em {@code [de, ate]} (máximo 90 dias inclusivos). */
  @Transactional(readOnly = true)
  public List<LinhaDeMetricas> ler(LocalDate de, LocalDate ate) {
    Objects.requireNonNull(de, "de");
    Objects.requireNonNull(ate, "ate");
    long dias = ChronoUnit.DAYS.between(de, ate) + 1;
    if (de.isAfter(ate) || dias > MAXIMO_DIAS_CONSULTA) {
      throw CodigoPiloto.INTERVALO_INVALIDO.erro();
    }
    return repositorio.ler(de, ate).entrySet().stream()
        .map(entrada -> new LinhaDeMetricas(entrada.getKey(), normalizar(entrada.getValue())))
        .toList();
  }

  @Transactional(readOnly = true)
  public Optional<LocalDate> primeiroDia() {
    return repositorio.primeiroDia();
  }

  @Transactional(readOnly = true)
  public boolean urgenteVencida(LocalDate dia) {
    Objects.requireNonNull(dia, "dia");
    return moderacao.contar(IntervaloDeDia.de(dia), contasDeTeste.contasDeTeste()).urgenteVencida();
  }

  static Map<String, Long> normalizar(Map<String, Long> bruto) {
    Map<String, Long> completo = new LinkedHashMap<>();
    for (String nome : NomesDeMetricas.TODOS) {
      completo.put(nome, bruto.getOrDefault(nome, 0L));
    }
    return Collections.unmodifiableMap(completo);
  }
}
