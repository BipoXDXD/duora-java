package bipotheking.net.duora.eventos.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Registro;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams.Situacao;
import bipotheking.net.duora.eventos.web.StreamsSse;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Corridas com a primeira geração e com vencimento durante espera real por row lock. */
class ConcorrenciaDeStreamsTest extends BancoDeTeste {
  @Autowired private DataSource fonte;
  @Autowired private ContasDeTeste contas;
  @Autowired private StreamsSse coordenadorDaAplicacao;
  private NoDeEventos a;
  private NoDeEventos b;
  private ContaId conta;
  private UUID s1;
  private UUID s2;

  @BeforeEach
  void preparar() throws Exception {
    // Estes testes exercitam só os dois adapters; não há um terceiro cleanup concorrente da app.
    coordenadorDaAplicacao.stop();
    a = new NoDeEventos(fonte);
    b = new NoDeEventos(fonte);
    conta = contas.criarAtiva().id();
    s1 =
        jdbc.sql("select id from sessao where conta_id = :conta")
            .param("conta", conta.valor())
            .query(UUID.class)
            .single();
    s2 = UUID.randomUUID();
    jdbc.sql(
            """
            insert into sessao (id, conta_id, token_hash, criada_em, expira_em, renovada_em)
            values (:id, :conta, :resumo, clock_timestamp(), clock_timestamp() + interval '1 day', clock_timestamp())
            """)
        .param("id", s2)
        .param("conta", conta.valor())
        .param("resumo", Resumos.sha256(UUID.randomUUID().toString()))
        .update();
    jdbc.sql("update sessao set expira_em = clock_timestamp() + interval '1 day'").update();
    a.jdbc.sql("select 1").query(Integer.class).single();
    b.jdbc.sql("select 1").query(Integer.class).single();
  }

  @AfterEach
  void fechar() {
    try {
      a.close();
      b.close();
    } finally {
      coordenadorDaAplicacao.start();
    }
  }

  @Test
  void logoutDeS1InvalidaPrimeiroStreamDeS2CommitadoAntesDele() throws Exception {
    Registro registro = primeiraReservaContraFencing(false, false);
    assertThat(b.streams.situacao(registro)).isEqualTo(Situacao.INVALIDO);
    assertThat(
            jdbc.sql("select count(*) from sessao where id = :id")
                .param("id", s2)
                .query(Long.class)
                .single())
        .isOne();
  }

  @Test
  void rollbackDoLogoutNaoInvalidaPrimeiroStreamDeS2() throws Exception {
    Registro registro = primeiraReservaContraFencing(false, true);
    assertThat(b.streams.situacao(registro)).isEqualTo(Situacao.ATIVO);
    assertThat(
            jdbc.sql("select count(*) from sessao where conta_id = :conta")
                .param("conta", conta.valor())
                .query(Long.class)
                .single())
        .isEqualTo(2);
  }

  @Test
  void exclusaoRemovePrimeiraGeracaoELeaseQueEstavamInvisiveis() throws Exception {
    primeiraReservaContraFencing(true, false);
    verificarAusenciaDeEstado();
    b.streams.expirar(100);
    verificarAusenciaDeEstado();
  }

  private Registro primeiraReservaContraFencing(boolean excluir, boolean rollback)
      throws Exception {
    assertThat(
            jdbc.sql("select count(*) from stream_conta where conta_id = :conta")
                .param("conta", conta.valor())
                .query(Long.class)
                .single())
        .isZero();
    CountDownLatch reservou = new CountDownLatch(1);
    CountDownLatch permitirCommitReserva = new CountDownLatch(1);
    CountDownLatch terminouFencing = new CountDownLatch(1);
    CountDownLatch permitirCommitFencing = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<Registro> abertura =
          executor.submit(() ->
              b.transacao.execute(status -> {
                Registro registro = reservar(b, s2);
                // Há payload ligado ao lease invisível: a limpeza precisa removê-lo por cascade.
                b.streams.publicarEfemero(
                    conta, new Evento("fila.primeiro", Map.of()), Duration.ofSeconds(10));
                assertThat(
                        b.jdbc
                            .sql("select count(*) from stream_conta where conta_id = :conta")
                            .param("conta", conta.valor())
                            .query(Long.class)
                            .single())
                    .isOne();
                assertThat(
                        b.jdbc
                            .sql("select count(*) from stream_sse where id = :id")
                            .param("id", registro.id())
                            .query(Long.class)
                            .single())
                    .isOne();
                assertThat(
                        b.jdbc
                            .sql("select count(*) from stream_efemero where stream_id = :id")
                            .param("id", registro.id())
                            .query(Long.class)
                            .single())
                    .isOne();
                reservou.countDown();
                aguardar(permitirCommitReserva);
                return registro;
              }));
      assertThat(reservou.await(3, TimeUnit.SECONDS)).isTrue();
      Future<?> fencing =
          executor.submit(() ->
              a.transacao.executeWithoutResult(status -> {
                if (excluir) {
                  a.streams.excluir(conta);
                } else {
                  a.jdbc.sql("delete from sessao where id = :id").param("id", s1).update();
                  a.streams.encerrar(conta);
                }
                terminouFencing.countDown();
                aguardar(permitirCommitFencing);
                if (excluir) {
                  marcarExcluida(a);
                }
                if (rollback) {
                  status.setRollbackOnly();
                }
              }));
      try {
        // Antes do fix o UPDATE/DELETE vazio termina; depois, a advisory espera a primeira reserva.
        esperar(() -> terminouFencing.getCount() == 0 || esperandoLock(a));
        permitirCommitReserva.countDown();
        Registro registro = abertura.get(3, TimeUnit.SECONDS);
        assertThat(terminouFencing.await(3, TimeUnit.SECONDS)).isTrue();
        permitirCommitFencing.countDown();
        fencing.get(3, TimeUnit.SECONDS);
        return registro;
      } finally {
        permitirCommitReserva.countDown();
        permitirCommitFencing.countDown();
      }
    }
  }

  @Test
  void logoutCommitadoPrimeiroPermiteNovaConexaoDaOutraSessao() {
    a.transacao.executeWithoutResult(status -> {
      a.jdbc.sql("delete from sessao where id = :id").param("id", s1).update();
      a.streams.encerrar(conta);
    });
    Registro novo = reservar(b, s2);
    assertThat(b.streams.situacao(novo)).isEqualTo(Situacao.ATIVO);
    assertThatThrownBy(() -> reservar(b, s1)).isInstanceOf(RuntimeException.class);
  }

  @Test
  void aberturaRecusadaAposExclusaoNaoCriaGeracaoMesmoSeChamadorCapturaErro() {
    a.transacao.executeWithoutResult(status -> {
      a.streams.excluir(conta);
      marcarExcluida(a);
    });
    b.transacao.executeWithoutResult(
        status -> assertThatThrownBy(() -> reservar(b, s2)).isInstanceOf(RuntimeException.class));
    verificarAusenciaDeEstado();
  }

  @Test
  void limpezaRemoveGeracaoOrfaDaContaJaExcluida() {
    a.jdbc
        .sql("insert into stream_conta (conta_id) values (:conta)")
        .param("conta", conta.valor())
        .update();
    marcarExcluida(a);
    a.streams.expirar(100);
    verificarAusenciaDeEstado();
  }

  @Test
  void suspensaoConcorrenteAoFencingPermiteCasRecusarERollbackRestaurarEstado() throws Exception {
    Registro registro = reservar(b, s2);
    b.streams.publicarEfemero(conta, new Evento("fila.antes", Map.of()), Duration.ofSeconds(10));
    a.transacao.executeWithoutResult(status -> {
      a.streams.excluir(conta);
      // A guarda de streams não pode antecipar um lock exclusivo da conta antes do CAS do dono.
      try (var executor = Executors.newSingleThreadExecutor()) {
        executor
            .submit(() ->
                b.jdbc
                    .sql("update conta set estado = 'SUSPENSA' where id = :id")
                    .param("id", conta.valor())
                    .update())
            .get(3, TimeUnit.SECONDS);
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
      assertThat(
              a.jdbc
                  .sql(
                      "update conta set estado = 'EXCLUIDA', email = null, data_nascimento = null, "
                          + "excluida_em = clock_timestamp() where id = :id and estado = 'ATIVA'")
                  .param("id", conta.valor())
                  .update())
          .isZero();
      status.setRollbackOnly();
    });
    assertThat(
            jdbc.sql("select count(*) from stream_conta where conta_id = :conta")
                .param("conta", conta.valor())
                .query(Long.class)
                .single())
        .isOne();
    assertThat(
            jdbc.sql("select count(*) from stream_sse where id = :id")
                .param("id", registro.id())
                .query(Long.class)
                .single())
        .isOne();
    assertThat(
            jdbc.sql("select count(*) from stream_efemero where stream_id = :id")
                .param("id", registro.id())
                .query(Long.class)
                .single())
        .isOne();
    assertThat(b.streams.situacao(registro)).isEqualTo(Situacao.INVALIDO);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void leaseQueVenceEnquantoEsperaLockNaoRessuscita(boolean rollbackDoBloqueador) throws Exception {
    Registro registro = reservar(a, s2);
    CountDownLatch consultaPreparada = new CountDownLatch(1);
    CountDownLatch executarConsulta = new CountDownLatch(1);
    AtomicBoolean primeira = new AtomicBoolean(true);
    b.antesDeExecutar =
        (conexao, sql) -> {
          if (sql.contains("stream_sse") && primeira.compareAndSet(true, false)) {
            consultaPreparada.countDown();
            aguardar(executarConsulta);
          }
        };
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<?> renovacao =
          executor.submit(() ->
              b.streams.renovar(
                  registro.instancia(), List.of(registro.id()), Duration.ofSeconds(5)));
      assertThat(consultaPreparada.await(3, TimeUnit.SECONDS)).isTrue();
      OffsetDateTime vencimento =
          jdbc.sql(
                  "update stream_sse set vence_em = clock_timestamp() + interval '180 milliseconds'"
                      + " where id = :id returning vence_em")
              .param("id", registro.id())
              .query(OffsetDateTime.class)
              .single();
      a.transacao.executeWithoutResult(status -> {
        a.jdbc
            .sql("select id from stream_sse where id = :id for update")
            .param("id", registro.id())
            .query(UUID.class)
            .single();
        executarConsulta.countDown();
        esperar(() -> esperandoLock(b));
        // O banco comprova a travessia da fronteira temporal; nenhum sleep decide o vencimento.
        esperar(() ->
            jdbc.sql("select clock_timestamp() >= :vence")
                .param("vence", vencimento)
                .query(Boolean.class)
                .single());
        if (rollbackDoBloqueador) {
          status.setRollbackOnly();
        }
      });
      renovacao.get(3, TimeUnit.SECONDS);
      OffsetDateTime persistido =
          jdbc.sql("select vence_em from stream_sse where id = :id")
              .param("id", registro.id())
              .query(OffsetDateTime.class)
              .single();
      assertThat(persistido)
          .as("renovação não altera a data de um lease que venceu no lock")
          .isEqualTo(vencimento);
      assertThat(a.streams.conectadas(List.of(conta))).isEmpty();
      assertThat(a.streams.situacao(registro)).isEqualTo(Situacao.INVALIDO);
    } finally {
      executarConsulta.countDown();
    }
  }

  private Registro reservar(NoDeEventos no, UUID sessao) {
    return no.streams.abrir(
        UUID.randomUUID(),
        UUID.randomUUID(),
        conta,
        sessao,
        Duration.ofSeconds(5),
        Duration.ofMinutes(30));
  }

  private void marcarExcluida(NoDeEventos no) {
    no.jdbc
        .sql(
            "update conta set estado = 'EXCLUIDA', email = null, data_nascimento = null, "
                + "excluida_em = clock_timestamp() where id = :conta")
        .param("conta", conta.valor())
        .update();
  }

  private void verificarAusenciaDeEstado() {
    assertThat(
            jdbc.sql("select count(*) from stream_conta where conta_id = :conta")
                .param("conta", conta.valor())
                .query(Long.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql("select count(*) from stream_sse where conta_id = :conta")
                .param("conta", conta.valor())
                .query(Long.class)
                .single())
        .isZero();
    assertThat(jdbc.sql("select count(*) from stream_efemero").query(Long.class).single()).isZero();
  }

  private boolean esperandoLock(NoDeEventos no) {
    return jdbc.sql(
                "select count(*) from pg_stat_activity where application_name = :nome and"
                    + " wait_event_type = 'Lock'")
            .param("nome", no.nome)
            .query(Long.class)
            .single()
        > 0;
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

  private static void esperar(BooleanSupplier condicao) {
    long limite = System.nanoTime() + Duration.ofSeconds(3).toNanos();
    while (!condicao.getAsBoolean()) {
      assertThat(System.nanoTime()).as("condição SQL/barreira no prazo").isLessThan(limite);
      try {
        TimeUnit.MILLISECONDS.sleep(2);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
    }
  }
}
