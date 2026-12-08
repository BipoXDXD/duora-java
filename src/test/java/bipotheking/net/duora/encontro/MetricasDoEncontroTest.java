package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.CenarioSorteado;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MetricasDoEncontroTest {

  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final MetricasDoEncontro metricas = new MetricasDoEncontro(registry);

  @Test
  void registraCriacaoPorCenarioSemPii() {
    metricas.aoCriar(new EncontroCriado("enc-1", "ANONIMA", "terraco"));
    metricas.aoCriar(new EncontroCriado("enc-2", "PAREADA", "praia"));
    metricas.aoCriar(new EncontroCriado("enc-3", "PRIVADA", "praia"));

    assertThat(contagem("duora.encontros.criados", "cenario", "terraco")).isEqualTo(1.0);
    assertThat(contagem("duora.encontros.criados", "cenario", "praia")).isEqualTo(2.0);
    exigirSemTagsDePii("duora.encontros.criados");
  }

  @Test
  void registraSorteioPorCenarioSemPii() {
    metricas.aoSortear(new CenarioSorteado("terraco", "pareamento"));
    metricas.aoSortear(new CenarioSorteado("praia", "privado"));

    assertThat(contagem("duora.encontros.sorteados", "cenario", "terraco")).isEqualTo(1.0);
    assertThat(contagem("duora.encontros.sorteados", "cenario", "praia")).isEqualTo(1.0);
    exigirSemTagsDePii("duora.encontros.sorteados");
  }

  @Test
  void registraEncerramentoPorMotivoECenarioSemPii() {
    ParDeContas par =
        ParDeContas.de(new ContaId(UUID.randomUUID()), new ContaId(UUID.randomUUID()));

    metricas.aoEncerrar(
        new EncontroEncerrado(
            "enc-1",
            par,
            EncontroEncerrado.Motivo.ACORDO,
            Optional.empty(),
            Instant.EPOCH,
            "praia"));

    Counter counter =
        registry
            .find("duora.encontros.encerrados")
            .tag("motivo", "ACORDO")
            .tag("cenario", "praia")
            .counter();
    assertThat(counter).isNotNull();
    assertThat(counter.count()).isEqualTo(1.0);
    exigirSemTagsDePii("duora.encontros.encerrados");
  }

  private double contagem(String nome, String chave, String valor) {
    Counter counter = registry.find(nome).tag(chave, valor).counter();
    return counter == null ? 0.0 : counter.count();
  }

  private void exigirSemTagsDePii(String nome) {
    for (Meter meter : registry.find(nome).meters()) {
      assertThat(meter.getId().getTags())
          .extracting(io.micrometer.core.instrument.Tag::getKey)
          .doesNotContain("email", "nome", "apelido", "conta", "ip", "token", "encontroId");
    }
  }
}
