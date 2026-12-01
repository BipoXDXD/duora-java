package bipotheking.net.duora.eventos.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.eventos.EstadoInicial;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Registro;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

/** O writer real, com autorização SQL real, sem um tick de registry mascarando a verificação. */
class AutorizacaoDosEnvelopesTest extends FixtureDeStreams {
  enum Envelope {
    RETRY,
    INICIAL,
    REPLAY,
    DURAVEL,
    EFEMERO,
    BATIMENTO
  }

  enum Revogacao {
    LOGOUT_DE_OUTRA_SESSAO,
    REMOVER_SESSAO,
    REVOGAR_TODAS,
    EXCLUIR
  }

  static Stream<Arguments> matriz() {
    return Stream.of(Envelope.values())
        .flatMap(envelope ->
            Stream.of(Revogacao.values()).map(revogacao -> Arguments.of(envelope, revogacao)));
  }

  @ParameterizedTest(name = "{0} depois de {1}")
  @MethodSource("matriz")
  void nenhumNovoEnvelopeDepoisDaAutorizacaoNegada(Envelope tipo, Revogacao revogacao)
      throws Exception {
    SessaoAtiva identidade =
        revogacao == Revogacao.LOGOUT_DE_OUTRA_SESSAO ? segundaSessao() : sessao;
    Registro registro =
        b.streams.abrir(
            UUID.randomUUID(),
            UUID.randomUUID(),
            identidade.conta(),
            identidade.id(),
            Duration.ofSeconds(5),
            Duration.ofMinutes(30));
    List<EstadoInicial> estados =
        tipo == Envelope.INICIAL
            ? List.of(conta ->
                List.of(
                    new Evento("fila.permitido", Map.of()), new Evento("fila.negado", Map.of())))
            : List.of();
    OptionalLong ultimo = OptionalLong.empty();
    if (tipo == Envelope.REPLAY) {
      long[] seq = gravarTres();
      ultimo = OptionalLong.of(seq[0]);
    }
    int checagemAlvo =
        switch (tipo) {
          case RETRY -> 2;
          case INICIAL, REPLAY -> 3;
          case DURAVEL -> 5;
          case EFEMERO, BATIMENTO -> 4;
        };
    int enviadosAntes =
        switch (tipo) {
          case RETRY -> 0;
          case INICIAL, REPLAY, BATIMENTO -> 1;
          case DURAVEL, EFEMERO -> 2;
        };
    CountDownLatch antesDaAutorizacao = new CountDownLatch(1);
    CountDownLatch autorizar = new CountDownLatch(1);
    AtomicInteger checagens = new AtomicInteger();
    b.antesDeExecutar =
        (conexao, sql) -> {
          if (sql.contains("select case when s.substituido")
              && checagens.incrementAndGet() == checagemAlvo) {
            antesDaAutorizacao.countDown();
            aguardar(autorizar);
          }
        };
    Captura cliente = new Captura();
    SimpleMeterRegistry metricas = new SimpleMeterRegistry();
    var ambiente =
        new bipotheking.net.duora.eventos.web.Stream.Ambiente(
            b.eventos,
            b.streams,
            estados,
            JsonMapper.builder().build(),
            tipo == Envelope.BATIMENTO ? Duration.ofMillis(50) : Duration.ofSeconds(25),
            metricas.counter("estouros"));
    var writer =
        new bipotheking.net.duora.eventos.web.Stream(
            registro, cliente, ambiente, 2000, fechado -> {});
    try {
      writer.iniciar(ultimo);
      if (tipo == Envelope.DURAVEL || tipo == Envelope.EFEMERO) {
        assertThat(cliente.proximo()).contains("retry:");
        if (tipo == Envelope.DURAVEL) {
          gravarTres();
          writer.acordar();
        } else {
          writer.efemero("fila.permitido", "{}");
          writer.efemero("fila.negado", "{}");
        }
      }
      assertThat(antesDaAutorizacao.await(3, TimeUnit.SECONDS))
          .as("barreira antes do envelope alvo")
          .isTrue();
      assertThat(cliente.tentativas).hasValue(enviadosAntes);
      if (revogacao == Revogacao.EXCLUIR) {
        assertThat(
                jdbc.sql("select count(*) from stream_conta where conta_id = :conta")
                    .param("conta", sessao.conta().valor())
                    .query(Long.class)
                    .single())
            .isOne();
        assertThat(
                jdbc.sql("select count(*) from stream_sse where id = :id")
                    .param("id", registro.id())
                    .query(Long.class)
                    .single())
            .isOne();
        a.streams.publicarEfemero(
            sessao.conta(), new Evento("fila.mailbox", Map.of()), Duration.ofSeconds(10));
        assertThat(
                jdbc.sql("select count(*) from stream_efemero where stream_id = :id")
                    .param("id", registro.id())
                    .query(Long.class)
                    .single())
            .isOne();
      }
      invalidar(revogacao, identidade);
      autorizar.countDown();
      cliente.esperarFim();
      assertThat(cliente.tentativas)
          .as("nenhuma tentativa de send do próximo envelope")
          .hasValue(enviadosAntes);
      assertThat(cliente.blocos)
          .allSatisfy(bloco -> assertThat(bloco).doesNotContain("fila.negado"));
      if (revogacao == Revogacao.LOGOUT_DE_OUTRA_SESSAO) {
        assertThat(
                jdbc.sql("select count(*) from sessao where id = :id")
                    .param("id", identidade.id())
                    .query(Long.class)
                    .single())
            .isOne();
      }
      if (revogacao == Revogacao.EXCLUIR) {
        semEstadoCompartilhado();
      }
    } finally {
      autorizar.countDown();
      writer.encerrar(null);
      metricas.close();
    }
  }

  private long[] gravarTres() {
    return a.transacao.execute(status -> {
      a.eventos.travarConta(sessao.conta());
      return new long[] {
        a.eventos.gravar(sessao.conta(), new Evento("fila.base", Map.of()), Instant.now()),
        a.eventos.gravar(sessao.conta(), new Evento("fila.permitido", Map.of()), Instant.now()),
        a.eventos.gravar(sessao.conta(), new Evento("fila.negado", Map.of()), Instant.now())
      };
    });
  }

  private void invalidar(Revogacao revogacao, SessaoAtiva identidade) {
    switch (revogacao) {
      case LOGOUT_DE_OUTRA_SESSAO -> sessoes.sair(sessao.conta(), token);
      case REMOVER_SESSAO ->
          jdbc.sql("delete from sessao where id = :id").param("id", identidade.id()).update();
      case REVOGAR_TODAS -> sessoes.revogarTodas(sessao.conta());
      case EXCLUIR -> exclusao.excluir(sessao.conta(), true);
    }
  }

  private void semEstadoCompartilhado() {
    assertThat(
            jdbc.sql("select count(*) from stream_conta where conta_id = :conta")
                .param("conta", sessao.conta().valor())
                .query(Long.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql("select count(*) from stream_sse where conta_id = :conta")
                .param("conta", sessao.conta().valor())
                .query(Long.class)
                .single())
        .isZero();
    assertThat(jdbc.sql("select count(*) from stream_efemero").query(Long.class).single()).isZero();
  }

  private static void aguardar(CountDownLatch latch) {
    try {
      if (!latch.await(5, TimeUnit.SECONDS)) {
        throw new IllegalStateException("autorização não liberada");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
