package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.encontro.SalasDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

/** As pausas preservam a leitura/efeito real e controlam só a ordem entre as duas requisições. */
@Import(EntregaEspia.class)
@Execution(ExecutionMode.SAME_THREAD)
class ExclusaoConcorrenteDoConviteTest extends BancoDeTeste {
  @Autowired private EncontrosPrivados privados;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private ContasDeTeste contas;
  @Autowired private SalasDeTeste salas;
  @Autowired private TransactionTemplate transacao;
  @MockitoSpyBean private Perfis perfis;
  @MockitoSpyBean private HistoricoDeCenarios historico;
  @MockitoSpyBean private AberturaDeEncontro encontros;

  private final ExecutorService executor = Executors.newFixedThreadPool(2);
  private final CountDownLatch continuar = new CountDownLatch(1);
  private ContaId ana;
  private ContaId bruno;

  @BeforeEach
  void preparar() {
    salas.esquecerTodas();
    ana = contas.criar("Ana", LocalDate.of(1990, 3, 4)).id();
    bruno = contas.criar("Bruno", LocalDate.of(1990, 3, 4)).id();
    // Sem uso diário e sem fila: reproduz a janela que não tinha outra trava incidental.
    jdbc.sql("update conta set ativada_em = ativada_em - interval '8 days'").update();
  }

  @AfterEach
  void encerrar() throws InterruptedException {
    continuar.countDown();
    executor.shutdown();
    assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
    salas.esquecerTodas();
  }

  @Test
  void exclusaoDisputandoComApelidoJaLidoNaoDeixaConviteNemHistorico() throws Exception {
    CountDownLatch apelidoLido = new CountDownLatch(1);
    AtomicInteger leituras = new AtomicInteger();
    doAnswer(
            chamada -> {
              Object lido = chamada.callRealMethod();
              if (ana.equals(chamada.getArgument(0)) && leituras.incrementAndGet() == 2) {
                apelidoLido.countDown();
                aguardar(continuar);
              }
              return lido;
            })
        .when(perfis)
        .publico(any(ContaId.class));
    Future<ConvitePrivado> criacao = executor.submit(() -> criar(ana));
    assertThat(apelidoLido.await(5, TimeUnit.SECONDS)).isTrue();
    AtomicInteger pid = new AtomicInteger();
    CountDownLatch excluindo = new CountDownLatch(1);
    Future<?> apagando = excluirEmOutraRequisicao(ana, pid, excluindo);
    try {
      assertThat(excluindo.await(5, TimeUnit.SECONDS)).isTrue();
      esperarTravaOuCommit(apagando, pid.get());
    } finally {
      continuar.countDown();
    }
    ConvitePrivado convite = criacao.get(10, TimeUnit.SECONDS);
    // get só retorna depois do commit e de todos os callbacks afterCommit da exclusão.
    apagando.get(10, TimeUnit.SECONDS);

    assertConviteInutilizavel(convite);
    assertThat(historico.jogados(ana)).isEmpty();
    assertThat(encontros.encontroAtivoDe(ana)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void exclusaoDisputandoComAceitacaoNaoPermiteRegravarHistoricoDepoisDaLimpeza(
      boolean excluirConvidado) throws Exception {
    ContaId excluida = excluirConvidado ? bruno : ana;
    ConvitePrivado convite = criar(ana);
    CountDownLatch antesDoHistorico = new CountDownLatch(1);
    doAnswer(
            chamada -> {
              if (ana.equals(chamada.getArgument(0))) {
                antesDoHistorico.countDown();
                aguardar(continuar);
              }
              return chamada.callRealMethod();
            })
        .when(historico)
        .registrar(any(ContaId.class), anyString());
    Future<EncontroAberto> entrada =
        executor.submit(() -> privados.entrar(bruno, convite.convite(), null));
    assertThat(antesDoHistorico.await(5, TimeUnit.SECONDS)).isTrue();
    AtomicInteger pid = new AtomicInteger();
    CountDownLatch excluindo = new CountDownLatch(1);
    Future<?> apagando = excluirEmOutraRequisicao(excluida, pid, excluindo);
    try {
      assertThat(excluindo.await(5, TimeUnit.SECONDS)).isTrue();
      esperarTravaOuCommit(apagando, pid.get());
    } finally {
      continuar.countDown();
    }
    entrada.get(10, TimeUnit.SECONDS);
    apagando.get(10, TimeUnit.SECONDS);

    assertThat(historico.jogados(excluida)).isEmpty();
    assertThat(encontros.encontroAtivoDe(excluida)).isEmpty();
  }

  @Test
  void conviteResidualDaContaExcluidaNaoPodeSerAceito() {
    ConvitePrivado convite = criar(ana);
    // Falha do efeito em memória é tolerada por B4: a validação transacional continua necessária.
    doNothing().when(encontros).cancelarDaContaExcluida(ana);
    exclusao.excluir(ana, true);

    assertConviteInutilizavel(convite);
    assertThat(historico.jogados(ana)).isEmpty();
  }

  @Test
  void criacaoConfirmadaAntesDaExclusaoTemConviteCancelado() {
    ConvitePrivado convite = criar(ana);

    exclusao.excluir(ana, true);

    assertConviteInutilizavel(convite);
    assertThat(historico.jogados(ana)).isEmpty();
  }

  @Test
  void exclusaoQueVoltaAtrasLiberaABarreiraEPreservaOConvite() throws Exception {
    ConvitePrivado convite = criar(ana);
    transacao.executeWithoutResult(status -> {
      exclusao.excluir(ana, true);
      status.setRollbackOnly();
    });

    EncontroAberto aberto =
        executor
            .submit(() -> privados.entrar(bruno, convite.convite(), null))
            .get(10, TimeUnit.SECONDS);

    assertThat(aberto.a()).isEqualTo(ana);
    assertThat(historico.jogados(ana)).containsExactly("terraco");
    assertThat(encontros.encontroAtivoDe(ana)).contains(convite.encontroId());
  }

  private ConvitePrivado criar(ContaId conta) {
    return privados.criar(conta, Optional.of("terraco"), null);
  }

  private void assertConviteInutilizavel(ConvitePrivado convite) {
    assertThatThrownBy(() -> privados.entrar(bruno, convite.convite(), null))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoSala.CONVITE_INVALIDO));
  }

  private Future<?> excluirEmOutraRequisicao(
      ContaId conta, AtomicInteger pid, CountDownLatch excluindo) {
    return executor.submit(() ->
        transacao.executeWithoutResult(_ -> {
          pid.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
          excluindo.countDown();
          exclusao.excluir(conta, true);
        }));
  }

  /** Não solta a criação por sleep: espera a exclusão comitar ou bloquear numa trava real. */
  private void esperarTravaOuCommit(Future<?> apagando, int pid) throws Exception {
    long fim = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (System.nanoTime() < fim) {
      if (apagando.isDone()) {
        apagando.get();
        return;
      }
      boolean bloqueada =
          jdbc.sql(
                  """
                  select exists(select 1 from pg_stat_activity where pid = :pid and wait_event_type = 'Lock')
                  """)
              .param("pid", pid)
              .query(Boolean.class)
              .single();
      if (bloqueada) {
        return;
      }
      Thread.sleep(10);
    }
    throw new AssertionError("A exclusão não terminou nem esperou uma trava");
  }

  private static void aguardar(CountDownLatch latch) throws InterruptedException {
    if (!latch.await(10, TimeUnit.SECONDS)) {
      throw new AssertionError("A outra requisição não liberou a continuação");
    }
  }
}
