package bipotheking.net.duora.eventos.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class RevogacaoCompartilhadaTest extends FixtureDeStreams {
  @Test
  void logoutERevogacaoRemotosFechamOciosoEBacklog() throws Exception {
    Captura cliente = abrir(streamsB);
    sessoes.revogarTodas(sessao.conta());
    cliente.esperarFim();
    assertThat(streamsA.conectada(sessao.conta())).isFalse();
    assertThat(cliente.blocos).isEmpty();
  }

  @Test
  void sessaoApagadaSemGanchoFechaStreamRemoto() throws Exception {
    Captura cliente = abrir(streamsB);
    jdbc.sql("delete from sessao where id = :id").param("id", sessao.id()).update();
    cliente.esperarFim();
    assertThat(cliente.blocos).isEmpty();
  }

  @Test
  void rollbackDaRevogacaoMantemSessaoEStream() throws Exception {
    Captura cliente = abrir(streamsB);
    a.transacao.executeWithoutResult(status -> {
      a.jdbc.sql("delete from sessao where id = :id").param("id", sessao.id()).update();
      a.streams.encerrar(sessao.conta());
      status.setRollbackOnly();
    });
    publicar(a, "fila.depoisDoRollback");
    assertThat(cliente.proximo()).contains("fila.depoisDoRollback");
  }

  @Test
  void writerBloqueadoNaoAtrasaFencing() throws Exception {
    Captura cliente = abrir(streamsB);
    cliente.bloquear = true;
    publicar(a, "fila.emVoo");
    assertThat(cliente.entrouNoEnvio.await(3, TimeUnit.SECONDS)).isTrue();
    try {
      a.streams.encerrar(sessao.conta());
      cliente.esperarFim();
      assertThat(streamsB.conectada(sessao.conta())).isFalse();
    } finally {
      cliente.liberarEnvio.countDown();
    }
  }

  @Test
  void falhaDePoolFechaNaPrimeiraTentativaSemEsperarLease() throws Exception {
    Captura cliente = abrir(streamsB);
    long inicio = System.nanoTime();
    try (Connection primeira = b.pool.getConnection();
        Connection segunda = b.pool.getConnection()) {
      assertThat(primeira.isClosed()).isFalse();
      assertThat(segunda.isClosed()).isFalse();
      cliente.esperarFim();
      assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio)).isLessThan(3000);
      assertThat(cliente.blocos).isEmpty();
    }
  }
}
