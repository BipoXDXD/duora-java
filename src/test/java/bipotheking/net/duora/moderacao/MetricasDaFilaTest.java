package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import bipotheking.net.duora.web.RelogioDeTeste;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class MetricasDaFilaTest {

  private static final Instant BASE = Instant.parse("2026-11-22T12:00:00Z");

  @Test
  void gaugesRefletemEstadoDaFilaEIdadeMaxima() {
    RelogioDeTeste relogio = new RelogioDeTeste(BASE);
    ResumoDaFila resumo = mock(ResumoDaFila.class);
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    when(resumo.agora())
        .thenReturn(
            new EstadoDaFila(
                2,
                3,
                4,
                5,
                6,
                7,
                1,
                8,
                Optional.of(BASE.minusSeconds(125)),
                Optional.of(BASE.plusSeconds(300))));

    new MetricasDaFila(resumo, relogio, registry);

    assertThat(registry.get("duora.moderacao.pendentes").tag("severidade", "p0").gauge().value())
        .isEqualTo(2.0);
    assertThat(registry.get("duora.moderacao.pendentes").tag("severidade", "p1").gauge().value())
        .isEqualTo(3.0);
    assertThat(registry.get("duora.moderacao.pendentes").tag("severidade", "p2").gauge().value())
        .isEqualTo(4.0);
    assertThat(registry.get("duora.moderacao.fotos.pendentes").gauge().value()).isEqualTo(5.0);
    assertThat(registry.get("duora.moderacao.recursos.pendentes").gauge().value()).isEqualTo(6.0);
    assertThat(registry.get("duora.moderacao.denuncias_publicas.pendentes").gauge().value())
        .isEqualTo(7.0);
    assertThat(registry.get("duora.moderacao.casos.abertos").gauge().value()).isEqualTo(1.0);
    assertThat(registry.get("duora.moderacao.vencidas").gauge().value()).isEqualTo(8.0);
    assertThat(registry.get("duora.moderacao.idade.maxima.segundos").gauge().value())
        .isEqualTo(125.0);
  }

  @Test
  void idadeMaximaEhZeroQuandoNaoHaPendencias() {
    RelogioDeTeste relogio = new RelogioDeTeste(BASE);
    ResumoDaFila resumo = mock(ResumoDaFila.class);
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    when(resumo.agora())
        .thenReturn(new EstadoDaFila(0, 0, 0, 0, 0, 0, 0, 0, Optional.empty(), Optional.empty()));

    new MetricasDaFila(resumo, relogio, registry);

    assertThat(registry.get("duora.moderacao.idade.maxima.segundos").gauge().value()).isZero();
  }

  @Test
  void cacheDe30SegundosEvitaConsultasRepetidasEAtualizaAposExpirar() {
    RelogioDeTeste relogio = new RelogioDeTeste(BASE);
    ResumoDaFila resumo = mock(ResumoDaFila.class);
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    EstadoDaFila primeiro =
        new EstadoDaFila(
            1, 0, 0, 0, 0, 0, 0, 0, Optional.of(BASE.minusSeconds(10)), Optional.empty());
    EstadoDaFila segundo =
        new EstadoDaFila(
            4, 0, 0, 0, 0, 0, 0, 1, Optional.of(BASE.minusSeconds(60)), Optional.empty());
    when(resumo.agora()).thenReturn(primeiro, segundo);

    new MetricasDaFila(resumo, relogio, registry);

    assertThat(registry.get("duora.moderacao.pendentes").tag("severidade", "p0").gauge().value())
        .isEqualTo(1.0);
    relogio.avancar(Duration.ofSeconds(29));
    assertThat(registry.get("duora.moderacao.pendentes").tag("severidade", "p0").gauge().value())
        .isEqualTo(1.0);
    assertThat(registry.get("duora.moderacao.vencidas").gauge().value()).isZero();
    verify(resumo, times(1)).agora();

    relogio.avancar(Duration.ofSeconds(1));
    assertThat(registry.get("duora.moderacao.pendentes").tag("severidade", "p0").gauge().value())
        .isEqualTo(4.0);
    assertThat(registry.get("duora.moderacao.vencidas").gauge().value()).isEqualTo(1.0);
    verify(resumo, times(2)).agora();
  }

  @Test
  void cacheEhSeguroSobLeituraConcorrente() throws Exception {
    RelogioDeTeste relogio = new RelogioDeTeste(BASE);
    ResumoDaFila resumo = mock(ResumoDaFila.class);
    AtomicInteger chamadas = new AtomicInteger();
    when(resumo.agora())
        .thenAnswer(_ -> {
          chamadas.incrementAndGet();
          return new EstadoDaFila(3, 0, 0, 0, 0, 0, 0, 0, Optional.empty(), Optional.empty());
        });
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    new MetricasDaFila(resumo, relogio, registry);

    int threads = 8;
    CountDownLatch largada = new CountDownLatch(1);
    List<Callable<Double>> tarefas = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      tarefas.add(() -> {
        assertThat(largada.await(5, TimeUnit.SECONDS)).isTrue();
        return registry.get("duora.moderacao.pendentes").tag("severidade", "p0").gauge().value();
      });
    }
    try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
      List<Future<Double>> futuros = new ArrayList<>();
      for (Callable<Double> tarefa : tarefas) {
        futuros.add(pool.submit(tarefa));
      }
      largada.countDown();
      for (Future<Double> futuro : futuros) {
        assertThat(futuro.get(5, TimeUnit.SECONDS)).isEqualTo(3.0);
      }
    }

    assertThat(chamadas.get()).isEqualTo(1);
  }
}
