package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaResumo;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.perfil.PausaDaConta;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Revalida a elegibilidade depois do preflight do POST, antes de inserir/publicar na fila. */
class FilaElegibilidadeConcorrenteTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private Perfis perfis;
  @Autowired private PausaDaConta pausa;
  @MockitoSpyBean private ConsultaDeContas consulta;

  private final ExecutorService executor = Executors.newSingleThreadExecutor();
  private final CountDownLatch leituraInicial = new CountDownLatch(1);
  private final CountDownLatch continuar = new CountDownLatch(1);
  private final AtomicReference<LeituraDeEntrada> leitura = new AtomicReference<>();

  @AfterEach
  void encerrarExecutor() throws InterruptedException {
    continuar.countDown();
    executor.shutdownNow();
    assertThat(executor.awaitTermination(10, TimeUnit.SECONDS))
        .as("a requisição concorrente terminou antes de liberar o contexto")
        .isTrue();
  }

  @Test
  void suspensaoDepoisDaAutenticacaoEDaLeituraInicialRecusaEntrada() throws Exception {
    ContaDeTeste conta = contas.criar("Lia", LocalDate.of(1995, 3, 4));
    Future<ResultActions> entrada = iniciarEntradaComLeituraPausada(conta);
    aguardarLeituraAutenticada(conta, entrada);

    assertThat(
            jdbc.sql("update conta set estado = 'SUSPENSA' where id = :conta")
                .param("conta", conta.id().valor())
                .update())
        .isEqualTo(1);
    assertThat(estadoDaConta(conta)).isEqualTo("SUSPENSA");
    assertThat(entrada.isDone()).isFalse();

    continuar.countDown();

    assertRecusaSemFilaNemEventos(
        conta, entrada.get(10, TimeUnit.SECONDS).andReturn(), "PERFIL_INCOMPLETO");
  }

  @Test
  void pausaDoPerfilDepoisDaAutenticacaoEDaLeituraInicialRecusaEntrada() throws Exception {
    ContaDeTeste conta = contas.criar("Lia", LocalDate.of(1995, 3, 4));
    Future<ResultActions> entrada = iniciarEntradaComLeituraPausada(conta);
    aguardarLeituraAutenticada(conta, entrada);

    pausa.pausar(conta.id());
    assertThat(pausa.pausada(conta.id())).isTrue();
    assertThat(estadoDaConta(conta)).isEqualTo("ATIVA");
    assertThat(entrada.isDone()).isFalse();

    continuar.countDown();

    assertRecusaSemFilaNemEventos(
        conta, entrada.get(10, TimeUnit.SECONDS).andReturn(), "CONTA_PAUSADA");
  }

  private Future<ResultActions> iniciarEntradaComLeituraPausada(ContaDeTeste conta) {
    assertThat(perfis.prontidao(conta.id()).prontoParaFila()).isTrue();
    assertThat(pausa.pausada(conta.id())).isFalse();
    assertSemFilaNemEventos(conta);
    AtomicBoolean bloquear = new AtomicBoolean(true);
    doAnswer(
            chamada -> {
              Object resultado = chamada.callRealMethod();
              if (chamadaDiretaDaEntrada() && bloquear.compareAndSet(true, false)) {
                ContaResumo resumo =
                    ContaResumo.class.cast(((Optional<?>) resultado).orElseThrow());
                leitura.set(
                    new LeituraDeEntrada(
                        resumo,
                        sessaoAutenticada(),
                        TransactionSynchronizationManager.isActualTransactionActive()));
                leituraInicial.countDown();
                assertThat(continuar.await(10, TimeUnit.SECONDS))
                    .as("mudança de elegibilidade confirmada antes de continuar o POST")
                    .isTrue();
              }
              return resultado;
            })
        .when(consulta)
        .porId(conta.id());
    return executor.submit(() ->
        mvc.perform(
            post("/api/fila")
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
                .cookie(cookieDe(conta))));
  }

  private void aguardarLeituraAutenticada(ContaDeTeste conta, Future<ResultActions> entrada)
      throws InterruptedException {
    assertThat(leituraInicial.await(10, TimeUnit.SECONDS))
        .as("o POST chegou à leitura real de Fila.entrar, depois de autenticar")
        .isTrue();
    LeituraDeEntrada observada = Objects.requireNonNull(leitura.get());
    assertThat(observada.sessao().conta()).isEqualTo(conta.id());
    assertThat(observada.sessao().estado()).isEqualTo(EstadoConta.ATIVA);
    assertThat(observada.resumo().id()).isEqualTo(conta.id());
    assertThat(observada.resumo().estado()).isEqualTo(EstadoConta.ATIVA);
    assertThat(observada.emTransacao()).isFalse();
    assertThat(entrada.isDone()).isFalse();
  }

  /** A leitura de Perfis não é a leitura direta de Fila, independentemente de quantas ocorrerem. */
  private static boolean chamadaDiretaDaEntrada() {
    return StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)
        .walk(quadros ->
            quadros
                .filter(quadro ->
                    quadro.getDeclaringClass() == Fila.class
                        || quadro.getDeclaringClass() == Perfis.class)
                .findFirst()
                .map(quadro ->
                    quadro.getDeclaringClass() == Fila.class
                        && quadro.getMethodName().equals("entrar"))
                .orElse(false));
  }

  /** A sessão vem dos atributos que o interceptor real validou, sem fabricar autenticação. */
  private static SessaoAtiva sessaoAutenticada() {
    HttpServletRequest requisicao =
        ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
    return Collections.list(requisicao.getAttributeNames()).stream()
        .map(requisicao::getAttribute)
        .filter(SessaoAtiva.class::isInstance)
        .map(SessaoAtiva.class::cast)
        .findFirst()
        .orElseThrow(() -> new AssertionError("POST sem sessão validada pelo interceptor"));
  }

  private String estadoDaConta(ContaDeTeste conta) {
    return jdbc.sql("select estado from conta where id = :conta")
        .param("conta", conta.id().valor())
        .query(String.class)
        .single();
  }

  private void assertSemFilaNemEventos(ContaDeTeste conta) {
    assertThat(linhasNaFila(conta)).isZero();
    assertThat(eventosDaConta(conta)).isZero();
  }

  /** Lê as duas contagens antes das assertions HTTP, para uma recusa ausente não esconder SQL. */
  private void assertRecusaSemFilaNemEventos(
      ContaDeTeste conta, MvcResult resposta, String codigo) {
    long linhas = linhasNaFila(conta);
    long eventos = eventosDaConta(conta);
    assertSoftly(soft -> {
      soft.assertThatCode(() -> status().isUnprocessableContent().match(resposta))
          .as("status HTTP da entrada recusada")
          .doesNotThrowAnyException();
      soft.assertThatCode(() -> jsonPath("$.codigo").value(codigo).match(resposta))
          .as("código da entrada recusada")
          .doesNotThrowAnyException();
      soft.assertThat(linhas).as("linhas na fila após a recusa").isZero();
      soft.assertThat(eventos).as("eventos após a recusa").isZero();
    });
  }

  private long linhasNaFila(ContaDeTeste conta) {
    return jdbc.sql("select count(*) from fila_espera where conta_id = :conta")
        .param("conta", conta.id().valor())
        .query(Long.class)
        .single();
  }

  private long eventosDaConta(ContaDeTeste conta) {
    return jdbc.sql("select count(*) from evento_conta where conta_id = :conta")
        .param("conta", conta.id().valor())
        .query(Long.class)
        .single();
  }

  private static Cookie cookieDe(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }

  private record LeituraDeEntrada(ContaResumo resumo, SessaoAtiva sessao, boolean emTransacao) {}
}
