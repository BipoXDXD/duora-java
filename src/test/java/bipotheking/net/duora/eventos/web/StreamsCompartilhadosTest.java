package bipotheking.net.duora.eventos.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.eventos.Evento;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StreamsCompartilhadosTest extends FixtureDeStreams {
  @Test
  void registroLocalEPrimeiroEnvelopeEsperamCommitDaReserva() throws Exception {
    Captura cliente =
        a.transacao.execute(status -> {
          Captura reservado = (Captura) streamsA.abrir(sessao, OptionalLong.empty());
          assertThat(reservado.blocos).isEmpty();
          return reservado;
        });
    assertThat(cliente.proximo()).contains("fila.inicial");
  }

  @Test
  void rollbackDaAberturaNaoRegistraNemEnvia() throws Exception {
    Captura cliente =
        a.transacao.execute(status -> {
          Captura reservado = (Captura) streamsA.abrir(sessao, OptionalLong.empty());
          assertThat(reservado.blocos).isEmpty();
          status.setRollbackOnly();
          return reservado;
        });
    cliente.esperarFim();
    assertThat(cliente.blocos).isEmpty();
    assertThat(streamsB.conectada(sessao.conta())).isFalse();
  }

  @Test
  void duravelCruzaInstanciaSemWakeupLocal() throws Exception {
    Captura cliente = abrir(streamsB);
    publicar(a, "fila.primeiro");
    publicar(a, "fila.segundo");
    assertThat(cliente.proximo()).contains("fila.primeiro", "id:", "valor");
    assertThat(cliente.proximo()).contains("fila.segundo", "id:");
    assertThat(streamsA.conectadas(Set.of(sessao.conta()))).containsExactly(sessao.conta());
  }

  @Test
  void efemeroCruzaInstanciaSemIdENaoReapareceNaReconexao() throws Exception {
    Captura antigo = abrir(streamsB);
    streamsA.efemero(sessao.conta(), new Evento("fila.momento", Map.of()));
    assertThat(antigo.proximo()).contains("fila.momento").doesNotContain("id:");
    antigo.complete();
    Captura novo = abrir(streamsB);
    publicar(a, "fila.marcador");
    assertThat(novo.proximo()).contains("fila.marcador").doesNotContain("fila.momento");
  }

  @Test
  void shutdownDeAPreservaPresencaEEntregaDeB() throws Exception {
    Captura clienteA = abrir(streamsA);
    Captura clienteB = abrir(streamsB);
    streamsA.stop();
    clienteA.esperarFim();
    assertThat(streamsB.conectada(sessao.conta())).isTrue();
    publicar(a, "fila.sobreviveu");
    assertThat(clienteB.proximo()).contains("fila.sobreviveu");
  }
}
