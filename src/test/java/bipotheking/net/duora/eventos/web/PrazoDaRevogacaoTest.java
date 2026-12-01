package bipotheking.net.duora.eventos.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.eventos.Evento;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Parâmetros produtivos e latência positiva de SQL/pool, distinguindo acionar e terminar rede. */
class PrazoDaRevogacaoTest extends FixtureDeStreams {
  enum Auxiliar {
    MAILBOX_COM_WRITER_BLOQUEADO,
    LIMPEZA
  }

  @ParameterizedTest
  @EnumSource(Auxiliar.class)
  void prazoProdutivoComSqlBemSucedidoEContencaoDoPoolFicaAbaixoDeTresSegundos(Auxiliar auxiliar)
      throws Exception {
    streamsB.stop();
    streamsB =
        registro(
            b,
            Duration.ofSeconds(1),
            Duration.ofSeconds(25),
            List.of(conta -> List.of(new Evento("fila.inicial", Map.of()))));
    CountDownLatch auxiliarPausado = new CountDownLatch(1);
    CountDownLatch liberarAuxiliar = new CountDownLatch(1);
    CountDownLatch validacaoAnteriorConcluiuSql = new CountDownLatch(1);
    CountDownLatch liberarValidacaoAnterior = new CountDownLatch(1);
    CountDownLatch proximaAquisicao = new CountDownLatch(1);
    CountDownLatch permitirAquisicao = new CountDownLatch(1);
    AtomicBoolean pausarAuxiliar = new AtomicBoolean();
    AtomicBoolean capturarValidacao = new AtomicBoolean();
    AtomicBoolean pausarAquisicao = new AtomicBoolean();
    AtomicInteger validacoesSqlBemSucedidas = new AtomicInteger();
    b.antesDeExecutar =
        (conexao, sql) -> {
          if (Thread.currentThread().getName().equals("eventos-validacao")) {
            // Consultas reais bem-sucedidas de 300 ms, próximas do timeout próprio de 400 ms.
            try (Statement atraso = conexao.createStatement()) {
              atraso.execute("select pg_sleep(0.30)");
            }
          }
        };
    b.depoisDeExecutar =
        (conexao, sql) -> {
          boolean renovacao =
              Thread.currentThread().getName().equals("eventos-validacao")
                  && sql.contains("update stream_sse s set vence_em");
          if (renovacao) {
            validacoesSqlBemSucedidas.incrementAndGet();
            if (auxiliarPausado.getCount() == 0 && capturarValidacao.compareAndSet(true, false)) {
              validacaoAnteriorConcluiuSql.countDown();
              aguardar(liberarValidacaoAnterior);
            }
          }
          boolean etapa =
              auxiliar == Auxiliar.MAILBOX_COM_WRITER_BLOQUEADO
                  ? sql.contains("with retirados")
                  : sql.contains("delete from stream_efemero") && !sql.contains("with retirados");
          if (Thread.currentThread().getName().equals("eventos-transporte")
              && etapa
              && pausarAuxiliar.compareAndSet(true, false)) {
            auxiliarPausado.countDown();
            aguardar(liberarAuxiliar);
          }
        };
    b.antesDeObterConexao =
        () -> {
          if (Thread.currentThread().getName().equals("eventos-validacao")
              && pausarAquisicao.compareAndSet(true, false)) {
            proximaAquisicao.countDown();
            aguardar(permitirAquisicao);
          }
        };
    Captura cliente = null;
    try {
      streamsB.start();
      cliente = abrir(streamsB);
      cliente.bloquearConclusao = true;
      if (auxiliar == Auxiliar.MAILBOX_COM_WRITER_BLOQUEADO) {
        cliente.bloquear = true;
        publicar(a, "fila.emVoo");
        assertThat(cliente.entrouNoEnvio.await(3, TimeUnit.SECONDS)).isTrue();
      }
      // O transporte continua livre até o send autorizado estar preparado. Só então o paramos.
      capturarValidacao.set(true);
      pausarAuxiliar.set(true);
      // A limpeza usa seu período produtivo de 5 s; não reduzimos a cadência para passar no teste.
      assertThat(auxiliarPausado.await(8, TimeUnit.SECONDS)).isTrue();
      assertThat(validacaoAnteriorConcluiuSql.await(3, TimeUnit.SECONDS)).isTrue();
      assertThat(a.streams.conectadas(List.of(sessao.conta()))).containsExactly(sessao.conta());
      assertThat(cliente.conclusaoAcionada.getCount()).isOne();
      int antes = validacoesSqlBemSucedidas.get();
      sessoes.sair(sessao.conta(), token);
      long commitDaRevogacao = System.nanoTime();
      pausarAquisicao.set(true);
      liberarValidacaoAnterior.countDown();
      assertThat(proximaAquisicao.await(2, TimeUnit.SECONDS)).isTrue();
      assertThat(b.pool.getConnectionTimeout()).isEqualTo(500);
      try (Connection ocupada = b.pool.getConnection()) {
        permitirAquisicao.countDown();
        esperar(() -> b.pool.getHikariPoolMXBean().getThreadsAwaitingConnection() > 0);
        // Uma consulta bem-sucedida ocupa a última conexão por 350 ms; a aquisição não falha.
        try (Statement trabalho = ocupada.createStatement()) {
          trabalho.execute("select pg_sleep(0.35)");
        }
      }
      assertThat(cliente.conclusaoAcionada.await(3, TimeUnit.SECONDS)).isTrue();
      long decorrido = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - commitDaRevogacao);
      assertThat(decorrido)
          .as("cadeia inteira: cadência, pool, consultas, commit e acionamento")
          .isLessThan(3000);
      assertThat(validacoesSqlBemSucedidas.get())
          .as("a validação que negou completou SQL, sem caminho de falha")
          .isGreaterThan(antes);
      assertThat(cliente.fim.getCount())
          .as("término físico deliberadamente ainda bloqueado")
          .isOne();
      assertThat(auxiliarPausado.getCount()).isZero();
      assertThat(liberarAuxiliar.getCount())
          .as("mailbox/cleanup não precisou terminar para o fencing")
          .isOne();
      assertThat(a.streams.conectadas(List.of(sessao.conta()))).isEmpty();
    } finally {
      permitirAquisicao.countDown();
      liberarValidacaoAnterior.countDown();
      liberarAuxiliar.countDown();
      if (cliente != null) {
        cliente.liberarEnvio.countDown();
        cliente.liberarConclusao.countDown();
      }
    }
    Objects.requireNonNull(cliente).esperarFim();
  }

  private static void aguardar(CountDownLatch latch) {
    try {
      if (!latch.await(10, TimeUnit.SECONDS)) {
        throw new IllegalStateException("barreira temporal não liberada");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
