package bipotheking.net.duora.piloto;

import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.piloto.dominio.RepositorioDeMetricas;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Recalcula diariamente os últimos 15 dias fechados ({@code D-1} a {@code D-15}) em {@code
 * metrica_diaria}, serializado por {@code pg_try_advisory_xact_lock}.
 */
@Component
public class CalculoDiarioDeMetricas {

  static final String CHAVE_TRAVA = "duora.piloto.metricas";
  static final int JANELA_DIAS = 15;
  static final String METRICA_ULTIMA_EXECUCAO = "duora.piloto.metricas.ultima.execucao";

  private final MetricasDoPiloto metricas;
  private final RepositorioDeMetricas repositorio;
  private final TransactionTemplate transacao;
  private final Clock relogio;
  private final AtomicReference<@Nullable Instant> ultimaExecucao = new AtomicReference<>();

  CalculoDiarioDeMetricas(
      MetricasDoPiloto metricas,
      RepositorioDeMetricas repositorio,
      TransactionTemplate transacao,
      Clock relogio,
      MeterRegistry meterRegistry) {
    this.metricas = Objects.requireNonNull(metricas, "metricas");
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.transacao = Objects.requireNonNull(transacao, "transacao");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
    Objects.requireNonNull(meterRegistry, "meterRegistry");
    Gauge.builder(
            METRICA_ULTIMA_EXECUCAO,
            ultimaExecucao,
            ref -> {
              Instant instante = ref.get();
              return instante == null ? 0.0 : instante.getEpochSecond();
            })
        .description("Instante (epoch s) da última execução do cálculo diário de métricas")
        .strongReference(true)
        .register(meterRegistry);
  }

  /** Recalcula D-1 a D-15; retorna {@code false} se outra instância já detém a trava. */
  public boolean executar() {
    Boolean executou =
        transacao.execute(_ -> {
          if (!repositorio.tentarTrava(CHAVE_TRAVA)) {
            return false;
          }
          LocalDate hoje = relogio.instant().atZone(IntervaloDeDia.FUSO).toLocalDate();
          for (int diasAtras = 1; diasAtras <= JANELA_DIAS; diasAtras++) {
            metricas.gravar(hoje.minusDays(diasAtras));
          }
          return true;
        });
    if (Boolean.TRUE.equals(executou)) {
      ultimaExecucao.set(relogio.instant());
      return true;
    }
    return false;
  }

  @Component
  @ConditionalOnProperty(
      name = "duora.agendamentos.habilitados",
      havingValue = "true",
      matchIfMissing = true)
  static class Agendamento {

    private final CalculoDiarioDeMetricas calculo;

    Agendamento(CalculoDiarioDeMetricas calculo) {
      this.calculo = Objects.requireNonNull(calculo, "calculo");
    }

    @Scheduled(cron = "${duora.piloto.metricas.cron}", zone = "America/Sao_Paulo")
    void executar() {
      calculo.executar();
    }
  }
}
