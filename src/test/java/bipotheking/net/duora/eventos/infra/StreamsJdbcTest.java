package bipotheking.net.duora.eventos.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Registro;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Situacao;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class StreamsJdbcTest extends BancoDeTeste {
  private static final Duration LEASE = Duration.ofSeconds(5);
  @Autowired private DataSource fonte;
  @Autowired private ContasDeTeste contas;
  private NoDeEventos a;
  private NoDeEventos b;
  private ContaId conta;
  private UUID sessao;

  @BeforeEach
  void preparar() throws Exception {
    a = new NoDeEventos(fonte);
    b = new NoDeEventos(fonte);
    conta = contas.criarAtiva().id();
    sessao =
        jdbc.sql("select id from sessao where conta_id = :conta")
            .param("conta", conta.valor())
            .query(UUID.class)
            .single();
    jdbc.sql("update sessao set expira_em = clock_timestamp() + interval '1 day'").update();
  }

  @AfterEach
  void fechar() {
    a.close();
    b.close();
  }

  @Test
  void presencaCompartilhadaUsaUmaConsultaPorLote() {
    reservar(a, UUID.randomUUID());
    ContaId ausente = contas.criarAtiva().id();
    b.comandos.clear();

    assertThat(b.streams.conectadas(List.of(conta, ausente))).containsExactly(conta);

    assertThat(b.comandos.stream().filter(sql -> sql.contains("select distinct"))).hasSize(1);
    assertThat(a.pool).isNotSameAs(b.pool);
    assertThat(a.streams).isNotSameAs(b.streams);
    assertThat(a.transacao).isNotSameAs(b.transacao);
  }

  @Test
  void limiteTresGlobalSubstituiMaisAntigos() throws Exception {
    Registro primeiro = reservar(a, UUID.randomUUID());
    Registro segundo = reservar(b, UUID.randomUUID());
    CyclicBarrier largada = new CyclicBarrier(3);
    List<Registro> novos = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(3)) {
      List<Future<Registro>> tarefas = new ArrayList<>();
      for (int i = 0; i < 3; i++) {
        NoDeEventos no = i % 2 == 0 ? a : b;
        tarefas.add(
            executor.submit(() -> {
              largada.await(5, TimeUnit.SECONDS);
              return reservar(no, UUID.randomUUID());
            }));
      }
      for (Future<Registro> tarefa : tarefas) {
        novos.add(tarefa.get(5, TimeUnit.SECONDS));
      }
    }
    assertThat(a.streams.situacao(primeiro)).isEqualTo(Situacao.SUBSTITUIDO);
    assertThat(b.streams.situacao(segundo)).isEqualTo(Situacao.SUBSTITUIDO);
    assertThat(novos).allSatisfy(r -> assertThat(a.streams.situacao(r)).isEqualTo(Situacao.ATIVO));
  }

  @Test
  void sessaoRemovidaOuContaSuspensaNaoAutorizaPresenca() {
    Registro registro = reservar(a, UUID.randomUUID());
    jdbc.sql("update conta set estado = 'SUSPENSA' where id = :conta")
        .param("conta", conta.valor())
        .update();
    assertThat(b.streams.situacao(registro)).isEqualTo(Situacao.INVALIDO);
    assertThat(b.streams.conectadas(Set.of(conta))).isEmpty();
    jdbc.sql("update conta set estado = 'ATIVA' where id = :conta")
        .param("conta", conta.valor())
        .update();
    jdbc.sql("delete from sessao where id = :id").param("id", sessao).update();
    assertThat(b.streams.situacao(registro)).isEqualTo(Situacao.INVALIDO);
    assertThat(b.streams.conectadas(Set.of(conta))).isEmpty();
    assertThatThrownBy(() -> reservar(b, UUID.randomUUID())).isInstanceOf(RuntimeException.class);
    b.streams.expirar(100);
    assertThat(jdbc.sql("select count(*) from stream_sse").query(Long.class).single()).isZero();
  }

  @Test
  void leaseVencidoNaoRessuscitaENovoNoNaoHerdaCallback() {
    UUID instancia = UUID.randomUUID();
    Registro antigo = reservar(a, instancia);
    jdbc.sql(
            "update stream_sse set vence_em = clock_timestamp() - interval '1 second' where id ="
                + " :id")
        .param("id", antigo.id())
        .update();

    assertThat(a.streams.renovar(instancia, List.of(antigo.id()), LEASE))
        .containsEntry(antigo.id(), Situacao.INVALIDO);
    assertThat(b.streams.conectadas(Set.of(conta))).isEmpty();
    Registro novo = reservar(b, UUID.randomUUID());
    a.streams.fechar(instancia, List.of(novo.id()));
    a.streams.fecharInstancia(instancia);
    assertThat(b.streams.situacao(novo)).isEqualTo(Situacao.ATIVO);
  }

  @Test
  void efemeroVaiSomenteParaConexoesExistentes() {
    UUID instancia = UUID.randomUUID();
    Registro antigo = reservar(b, instancia);
    a.streams.publicarEfemero(
        conta, new Evento("fila.efemero", Map.of("valor", 1)), Duration.ofSeconds(10));
    Registro novo = reservar(b, instancia);
    assertThat(b.streams.retirarEfemeros(instancia, 100))
        .extracting(RepositorioDeStreams.Efemero::stream)
        .containsExactly(antigo.id())
        .doesNotContain(novo.id());
    assertThat(a.streams.retirarEfemeros(instancia, 100)).isEmpty();
    a.streams.publicarEfemero(conta, new Evento("fila.efemero", Map.of()), Duration.ofSeconds(10));
    jdbc.sql("update stream_efemero set vence_em = clock_timestamp() - interval '1 second'")
        .update();
    assertThat(b.streams.retirarEfemeros(instancia, 100)).isEmpty();
  }

  @Test
  void rollbackDaRevogacaoMantemSessaoEStream() {
    Registro registro = reservar(b, UUID.randomUUID());
    a.transacao.executeWithoutResult(status -> {
      a.streams.encerrar(conta);
      status.setRollbackOnly();
    });
    assertThat(b.streams.situacao(registro)).isEqualTo(Situacao.ATIVO);
    a.streams.encerrar(conta);
    assertThat(b.streams.situacao(registro)).isEqualTo(Situacao.INVALIDO);
  }

  @Test
  void coordenacaoParticipaDaTransacaoSemContaminarTimeoutNemAbrirOutraConexao() {
    reservar(a, UUID.randomUUID());
    a.transacao.executeWithoutResult(status -> {
      String timeout = a.jdbc.sql("show statement_timeout").query(String.class).single();
      int pid = a.jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
      a.streams.conectadas(List.of(conta));
      a.streams.encerrar(conta);
      assertThat(a.jdbc.sql("show statement_timeout").query(String.class).single())
          .isEqualTo(timeout);
      assertThat(a.jdbc.sql("select pg_backend_pid()").query(Integer.class).single())
          .isEqualTo(pid);
      assertThat(a.pool.getHikariPoolMXBean().getActiveConnections()).isEqualTo(1);
    });
  }

  @Test
  void fonteSqlIgnoraDivergenciaDoClockJvm() {
    relogio.ajustar(INICIO.plus(Duration.ofDays(400)));
    Registro registro = reservar(a, UUID.randomUUID());
    assertThat(b.streams.situacao(registro)).isEqualTo(Situacao.ATIVO);
    jdbc.sql("update sessao set expira_em = clock_timestamp() - interval '1 second' where id = :id")
        .param("id", sessao)
        .update();
    relogio.ajustar(INICIO.minus(Duration.ofDays(400)));
    assertThat(a.streams.situacao(registro)).isEqualTo(Situacao.INVALIDO);
    assertThat(b.streams.conectadas(Set.of(conta))).isEmpty();
  }

  @Test
  void aberturaConcorrenteNaoSobreviveAoLogout() throws Exception {
    reservar(a, UUID.randomUUID());
    CountDownLatch reservou = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<Registro> abertura =
          executor.submit(() ->
              a.transacao.execute(status -> {
                Registro registro = reservar(a, UUID.randomUUID());
                reservou.countDown();
                try {
                  if (!liberar.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("reserva não liberada");
                  }
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException(e);
                }
                return registro;
              }));
      try {
        assertThat(reservou.await(3, TimeUnit.SECONDS)).isTrue();
        Future<?> logout =
            executor.submit(() ->
                b.transacao.executeWithoutResult(status -> {
                  b.jdbc.sql("delete from sessao where id = :id").param("id", sessao).update();
                  b.streams.encerrar(conta);
                }));
        long limite = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        while (jdbc.sql(
                    "select count(*) from pg_stat_activity where application_name = :no "
                        + "and wait_event_type = 'Lock' and wait_event = 'advisory' "
                        + "and query like '%pg_advisory_xact_lock%'")
                .param("no", b.nome)
                .query(Long.class)
                .single()
            == 0) {
          assertThat(System.nanoTime())
              .as("backend do nó B aguardando a guarda advisory da conta")
              .isLessThan(limite);
          TimeUnit.MILLISECONDS.sleep(5);
        }
        liberar.countDown();
        Registro registro = abertura.get(3, TimeUnit.SECONDS);
        logout.get(3, TimeUnit.SECONDS);
        assertThat(a.streams.situacao(registro)).isEqualTo(Situacao.INVALIDO);
        assertThatThrownBy(() -> reservar(a, UUID.randomUUID()))
            .isInstanceOf(RuntimeException.class);
      } finally {
        liberar.countDown();
      }
    }
  }

  @Test
  void retiradaConcorrenteNaoDuplicaEfemero() throws Exception {
    UUID instancia = UUID.randomUUID();
    reservar(a, instancia);
    a.streams.publicarEfemero(conta, new Evento("fila.agora", Map.of()), Duration.ofSeconds(10));
    CyclicBarrier largada = new CyclicBarrier(2);
    try (var executor = Executors.newFixedThreadPool(2)) {
      var primeiro =
          executor.submit(() -> {
            largada.await(3, TimeUnit.SECONDS);
            return a.streams.retirarEfemeros(instancia, 100);
          });
      var segundo =
          executor.submit(() -> {
            largada.await(3, TimeUnit.SECONDS);
            return b.streams.retirarEfemeros(instancia, 100);
          });
      assertThat(primeiro.get(3, TimeUnit.SECONDS).size() + segundo.get(3, TimeUnit.SECONDS).size())
          .isEqualTo(1);
    }
  }

  @Test
  void consultaPropriaTemTimeoutCurtoSemDeixarConfiguracaoNaConexao() {
    var curtas = new TransacoesCurtas(a.jdbc, a.transacao.getTransactionManager());
    long inicio = System.nanoTime();
    assertThatThrownBy(() ->
            curtas.executar(
                () -> a.jdbc.sql("select pg_sleep(2)").query((rs, linha) -> 1).single()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio)).isLessThan(1500);
    a.transacao.executeWithoutResult(status ->
        assertThat(a.jdbc.sql("show statement_timeout").query(String.class).single())
            .isEqualTo("0"));
  }

  @Test
  void mailboxNaoPulaCommitTardioComIdMenorDeOutraConta() throws Exception {
    UUID instancia = UUID.randomUUID();
    Registro primeiro = reservar(a, instancia);
    ContaId outra = contas.criarAtiva().id();
    UUID outraSessao =
        jdbc.sql("select id from sessao where conta_id = :conta")
            .param("conta", outra.valor())
            .query(UUID.class)
            .single();
    jdbc.sql("update sessao set expira_em = clock_timestamp() + interval '1 day' where id = :id")
        .param("id", outraSessao)
        .update();
    Registro segundo =
        b.streams.abrir(
            UUID.randomUUID(), instancia, outra, outraSessao, LEASE, Duration.ofMinutes(30));
    CountDownLatch gravou = new CountDownLatch(1);
    CountDownLatch permitirCommit = new CountDownLatch(1);
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<?> tardio =
          executor.submit(() ->
              a.transacao.executeWithoutResult(status -> {
                a.streams.publicarEfemero(
                    conta, new Evento("fila.idMenor", Map.of()), Duration.ofSeconds(10));
                gravou.countDown();
                try {
                  if (!permitirCommit.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("commit não liberado");
                  }
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException(e);
                }
              }));
      try {
        assertThat(gravou.await(3, TimeUnit.SECONDS)).isTrue();
        b.streams.publicarEfemero(
            outra, new Evento("fila.idMaior", Map.of()), Duration.ofSeconds(10));
        assertThat(b.streams.retirarEfemeros(instancia, 100))
            .extracting(RepositorioDeStreams.Efemero::stream)
            .containsExactly(segundo.id());
        permitirCommit.countDown();
        tardio.get(3, TimeUnit.SECONDS);
        assertThat(b.streams.retirarEfemeros(instancia, 100))
            .extracting(RepositorioDeStreams.Efemero::stream)
            .containsExactly(primeiro.id());
        assertThat(b.streams.retirarEfemeros(instancia, 100)).isEmpty();
      } finally {
        permitirCommit.countDown();
      }
    }
  }

  private Registro reservar(NoDeEventos no, UUID instancia) {
    return no.streams.abrir(
        UUID.randomUUID(), instancia, conta, sessao, LEASE, Duration.ofMinutes(30));
  }
}
