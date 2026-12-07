package bipotheking.net.duora.piloto;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.support.SimpleTriggerContext;

@Import(EncontrosDeTeste.class)
class CalculoDiarioDeMetricasTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1994, 5, 10);

  @Autowired private CalculoDiarioDeMetricas calculo;
  @Autowired private MetricasDoPiloto metricas;
  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private MeterRegistry meterRegistry;
  @Autowired private DataSource dataSource;
  @Autowired private ApplicationContext contexto;

  @Test
  void recalcularEIdempotenteERegistraGauge() {
    contas.criarReal("Ana", NASCIMENTO);
    relogio.avancar(Duration.ofDays(1));
    LocalDate ontem = relogio.instant().atZone(IntervaloDeDia.FUSO).toLocalDate().minusDays(1);

    assertThat(calculo.executar()).isTrue();
    List<LinhaDeMetricas> primeira = metricas.ler(ontem, ontem);
    long linhasPrimeira =
        jdbc.sql("select count(*) from metrica_diaria").query(Long.class).single();

    relogio.avancar(Duration.ofHours(1));
    assertThat(calculo.executar()).isTrue();
    List<LinhaDeMetricas> segunda = metricas.ler(ontem, ontem);
    long linhasSegunda = jdbc.sql("select count(*) from metrica_diaria").query(Long.class).single();

    assertThat(segunda).isEqualTo(primeira);
    assertThat(linhasSegunda).isEqualTo(linhasPrimeira);
    assertThat(primeira).hasSize(1);
    assertThat(primeira.getFirst().valores()).containsEntry("contas_novas", 1L);

    var gauge = meterRegistry.find(CalculoDiarioDeMetricas.METRICA_ULTIMA_EXECUCAO).gauge();
    assertThat(gauge).isNotNull();
    assertThat(gauge.value()).isEqualTo((double) relogio.instant().getEpochSecond());
  }

  @Test
  void decisaoAtrasadaAtualizaODiaAnterior() {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    String encontroId = pares.parear(ana, bia);
    UUID encontroUuid = UUID.fromString(encontroId);

    // Primeira decisão ainda no dia D (2026-11-22), segunda decisão só no dia D+1 (2026-11-23)
    Instant respostaAna = INICIO.plus(Duration.ofHours(2));
    Instant respostaBia = INICIO.plus(Duration.ofDays(1).plusHours(1));
    inserirDecisao(encontroUuid, ana.id().valor(), "SIM", respostaAna);

    // Job roda em D+1 recalculando D (apenas 1 resposta -> 0 completas)
    relogio.ajustar(INICIO.plus(Duration.ofDays(1).plusMinutes(30)));
    assertThat(calculo.executar()).isTrue();

    LocalDate diaD = INICIO.atZone(IntervaloDeDia.FUSO).toLocalDate();
    LocalDate diaD1 = diaD.plusDays(1);
    assertThat(metricas.ler(diaD, diaD).getFirst().valores())
        .containsEntry("decisoes_completas", 0L);

    // Segunda resposta chega em D+1; job roda em D+2 e recalcula D..D+1
    inserirDecisao(encontroUuid, bia.id().valor(), "SIM", respostaBia);
    relogio.ajustar(INICIO.plus(Duration.ofDays(2)));
    assertThat(calculo.executar()).isTrue();

    assertThat(metricas.ler(diaD, diaD).getFirst().valores())
        .containsEntry("decisoes_completas", 0L);
    assertThat(metricas.ler(diaD1, diaD1).getFirst().valores())
        .containsEntry("decisoes_completas", 1L);
  }

  @Test
  void duasInstanciasSimultaneasUmaSoRoda() throws Exception {
    try (Connection outraSessao = dataSource.getConnection();
        PreparedStatement lock =
            outraSessao.prepareStatement("select pg_try_advisory_lock(hashtext(?))");
        PreparedStatement unlock =
            outraSessao.prepareStatement("select pg_advisory_unlock(hashtext(?))")) {
      lock.setString(1, CalculoDiarioDeMetricas.CHAVE_TRAVA);
      try (ResultSet rs = lock.executeQuery()) {
        assertThat(rs.next()).isTrue();
        assertThat(rs.getBoolean(1)).isTrue();
      }
      try {
        assertThat(calculo.executar()).isFalse();
        assertThat(jdbc.sql("select count(*) from metrica_diaria").query(Long.class).single())
            .isZero();
      } finally {
        unlock.setString(1, CalculoDiarioDeMetricas.CHAVE_TRAVA);
        unlock.execute();
      }
    }

    assertThat(calculo.executar()).isTrue();
    assertThat(jdbc.sql("select count(*) from metrica_diaria").query(Long.class).single())
        .isEqualTo(15L * 22L);
  }

  @Test
  void agendamentoDesligadoNoTesteERodaAs4h15DeSaoPauloQuandoLigado() {
    assertThat(contexto.getBeanNamesForType(CalculoDiarioDeMetricas.Agendamento.class)).isEmpty();
    var semBanco =
        new ApplicationContextRunner()
            .withUserConfiguration(CalculoDiarioDeMetricas.Agendamento.class)
            .withBean(
                CalculoDiarioDeMetricas.class,
                () -> org.mockito.Mockito.mock(CalculoDiarioDeMetricas.class));

    semBanco
        .withPropertyValues("duora.agendamentos.habilitados=false")
        .run(c -> assertThat(c).doesNotHaveBean(CalculoDiarioDeMetricas.Agendamento.class));

    var meiaNoiteUtc = Instant.parse("2026-11-22T00:00:00Z");
    var relogioUtc = java.time.Clock.fixed(meiaNoiteUtc, ZoneOffset.UTC);
    semBanco
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withPropertyValues("spring.config.location=classpath:/application.properties")
        .withUserConfiguration(ComAgendamento.class)
        .run(c -> {
          assertThat(c).hasNotFailed().hasSingleBean(CalculoDiarioDeMetricas.Agendamento.class);
          assertThat(c.getBean(ScheduledTaskHolder.class).getScheduledTasks())
              .singleElement()
              .satisfies(tarefa -> {
                CronTask cron = (CronTask) tarefa.getTask();
                assertThat(cron.getExpression()).isEqualTo("0 15 4 * * *");
                assertThat(cron.getTrigger().nextExecution(new SimpleTriggerContext(relogioUtc)))
                    .isEqualTo(Instant.parse("2026-11-22T07:15:00Z"));
              });
        });
  }

  @EnableScheduling
  static class ComAgendamento {}

  private void inserirDecisao(UUID encontroId, UUID contaId, String resposta, Instant em) {
    jdbc.sql(
            """
            insert into decisao_encontro (encontro_id, conta_id, resposta, respondida_em)
            values (:encontro, :conta, :resposta, :em)
            """)
        .param("encontro", encontroId)
        .param("conta", contaId)
        .param("resposta", resposta)
        .param("em", OffsetDateTime.ofInstant(em, ZoneOffset.UTC))
        .update();
  }
}
