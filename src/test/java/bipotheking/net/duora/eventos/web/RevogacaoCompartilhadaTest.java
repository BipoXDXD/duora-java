package bipotheking.net.duora.eventos.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.eventos.Evento;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class RevogacaoCompartilhadaTest extends FixtureDeStreams {
  @Test
  void logoutERevogacaoRemotosFechamOciosoEBacklog() throws Exception {
    var outraSessao = segundaSessao();
    Captura cliente = (Captura) streamsB.abrir(outraSessao, OptionalLong.empty());
    try {
      assertThat(cliente.proximo()).contains("fila.inicial");
      cliente.bloquear = true;
      publicar(a, "fila.emVoo");
      assertThat(cliente.entrouNoEnvio.await(3, TimeUnit.SECONDS)).isTrue();
      publicar(a, "fila.backlogPrimeiro");
      publicar(a, "fila.backlogSegundo");
      streamsA.efemero(sessao.conta(), new Evento("fila.backlogEfemero", Map.of()));
      sessoes.sair(sessao.conta(), token);
      cliente.esperarFim();
      assertThat(
              jdbc.sql("select count(*) from sessao where id = :id")
                  .param("id", outraSessao.id())
                  .query(Long.class)
                  .single())
          .isOne();
    } finally {
      cliente.liberarEnvio.countDown();
    }
    assertThat(cliente.saiuDoEnvioBloqueado.await(3, TimeUnit.SECONDS)).isTrue();
    assertThat(cliente.tentativas).hasValue(2);
    assertThat(cliente.blocos).isEmpty();
    Captura ocioso = (Captura) streamsB.abrir(outraSessao, OptionalLong.empty());
    assertThat(ocioso.proximo()).contains("fila.inicial");
    sessoes.revogarTodas(sessao.conta());
    ocioso.esperarFim();
    assertThat(streamsA.conectada(sessao.conta())).isFalse();
    assertThat(ocioso.blocos).isEmpty();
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

  @Test
  void falhaSqlDaValidacaoFechaNaPrimeiraTentativa() throws Exception {
    Captura cliente = abrir(streamsB);
    AtomicBoolean falhou = new AtomicBoolean();
    b.antesDeExecutar =
        (conexao, sql) -> {
          if (Thread.currentThread().getName().equals("eventos-validacao")
              && sql.contains("stream_sse")
              && falhou.compareAndSet(false, true)) {
            throw new SQLException("falha de coordenação simulada");
          }
        };
    long inicio = System.nanoTime();
    cliente.esperarFim();
    assertThat(falhou).isTrue();
    assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio)).isLessThan(3000);
    assertThat(cliente.blocos).isEmpty();
  }

  @Test
  void rollbackDaExclusaoPreservaGeracaoLeaseMailboxEEntregaRemota() throws Exception {
    Captura cliente = abrir(streamsB);
    CountDownLatch retirando = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    AtomicBoolean primeira = new AtomicBoolean(true);
    b.antesDeExecutar =
        (conexao, sql) -> {
          if (sql.contains("with retirados") && primeira.compareAndSet(true, false)) {
            retirando.countDown();
            aguardar(liberar);
          }
        };
    try {
      assertThat(retirando.await(3, TimeUnit.SECONDS)).isTrue();
      a.streams.publicarEfemero(
          sessao.conta(), new Evento("fila.preservado", Map.of()), Duration.ofSeconds(10));
      assertThat(jdbc.sql("select count(*) from stream_efemero").query(Long.class).single())
          .isOne();
      transacaoDaAplicacao.executeWithoutResult(status -> {
        exclusao.excluir(sessao.conta(), true);
        assertThat(
                jdbc.sql("select count(*) from stream_conta where conta_id = :conta")
                    .param("conta", sessao.conta().valor())
                    .query(Long.class)
                    .single())
            .isZero();
        status.setRollbackOnly();
      });
      assertThat(
              jdbc.sql("select count(*) from stream_conta where conta_id = :conta")
                  .param("conta", sessao.conta().valor())
                  .query(Long.class)
                  .single())
          .isOne();
      assertThat(
              jdbc.sql("select count(*) from stream_sse where conta_id = :conta")
                  .param("conta", sessao.conta().valor())
                  .query(Long.class)
                  .single())
          .isOne();
      assertThat(jdbc.sql("select count(*) from stream_efemero").query(Long.class).single())
          .isOne();
    } finally {
      liberar.countDown();
    }
    assertThat(cliente.proximo()).contains("fila.preservado");
    publicar(a, "fila.posRollbackExclusao");
    assertThat(cliente.proximo()).contains("fila.posRollbackExclusao");
  }

  private static void aguardar(CountDownLatch latch) {
    try {
      if (!latch.await(5, TimeUnit.SECONDS)) {
        throw new IllegalStateException("barreira não liberada");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
