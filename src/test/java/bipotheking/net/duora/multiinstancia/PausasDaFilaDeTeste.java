package bipotheking.net.duora.multiinstancia;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.Fila;
import bipotheking.net.duora.sala.dominio.RepositorioDaFila;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Barreiras por nó: delegam todas as operações reais e só controlam a ordem do teste. */
final class PausasDaFilaDeTeste implements BeanPostProcessor {
  private final AtomicReference<Pausa> leitura = new AtomicReference<>();
  private final AtomicReference<Pausa> commit = new AtomicReference<>();

  Pausa aposResumo(ContaId conta, JdbcClient jdbc) {
    return armar(leitura, conta, jdbc, false);
  }

  Pausa antesDoCommit(ContaId conta, JdbcClient jdbc, boolean falhar) {
    return armar(commit, conta, jdbc, falhar);
  }

  private static Pausa armar(
      AtomicReference<Pausa> lugar, ContaId conta, JdbcClient jdbc, boolean falhar) {
    Pausa pausa = new Pausa(lugar, conta, jdbc, falhar);
    assertThat(lugar.compareAndSet(null, pausa)).as("uma barreira por etapa/nó").isTrue();
    return pausa;
  }

  @Override
  public Object postProcessAfterInitialization(Object bean, String nome) {
    Class<?> contrato;
    if (bean instanceof ConsultaDeContas) contrato = ConsultaDeContas.class;
    else if (bean instanceof RepositorioDaFila) contrato = RepositorioDaFila.class;
    else return bean;
    ProxyFactory proxy = new ProxyFactory(bean);
    proxy.setInterfaces(contrato);
    proxy.addAdvice(
        (MethodInterceptor)
            chamada -> {
              Object resultado = chamada.proceed();
              Object[] argumentos = chamada.getArguments();
              if (argumentos.length == 0 || !(argumentos[0] instanceof ContaId conta))
                return resultado;
              if (contrato == ConsultaDeContas.class
                  && chamada.getMethod().getName().equals("porId")
                  && leituraDiretaDaFila()) {
                Pausa pausa = leitura.get();
                if (pausa != null && pausa.conta.equals(conta)) pausa.parar();
              } else if (contrato == RepositorioDaFila.class
                  && chamada.getMethod().getName().equals("inserir")
                  && Boolean.TRUE.equals(resultado)) {
                Pausa pausa = commit.get();
                if (pausa != null && pausa.conta.equals(conta)) {
                  TransactionSynchronizationManager.registerSynchronization(
                      new TransactionSynchronization() {
                        @Override
                        public void beforeCommit(boolean somenteLeitura) {
                          pausa.parar();
                        }
                      });
                }
              }
              return resultado;
            });
    return proxy.getProxy();
  }

  private static boolean leituraDiretaDaFila() {
    return StackWalker.getInstance()
        .walk(pilha ->
            pilha
                .map(StackWalker.StackFrame::getClassName)
                .filter(nome ->
                    nome.equals(Fila.class.getName()) || nome.equals(Perfis.class.getName()))
                .findFirst()
                .filter(Fila.class.getName()::equals)
                .isPresent());
  }

  static final class Pausa implements AutoCloseable {
    private final AtomicReference<Pausa> lugar;
    private final ContaId conta;
    private final JdbcClient jdbc;
    private final boolean falhar;
    private final CountDownLatch chegou = new CountDownLatch(1);
    private final CountDownLatch liberar = new CountDownLatch(1);
    private final AtomicBoolean usada = new AtomicBoolean();
    private volatile boolean emTransacao;
    private volatile int pid;

    private Pausa(AtomicReference<Pausa> lugar, ContaId conta, JdbcClient jdbc, boolean falhar) {
      this.lugar = lugar;
      this.conta = conta;
      this.jdbc = jdbc;
      this.falhar = falhar;
    }

    private void parar() {
      if (!usada.compareAndSet(false, true)) return;
      emTransacao = TransactionSynchronizationManager.isActualTransactionActive();
      if (emTransacao) pid = jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
      chegou.countDown();
      try {
        assertThat(liberar.await(10, TimeUnit.SECONDS)).as("liberação da barreira HTTP").isTrue();
      } catch (InterruptedException falha) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Barreira HTTP interrompida", falha);
      }
      if (falhar) throw new IllegalStateException("Falha de commit deliberada pelo teste");
    }

    void esperar(boolean transacaoEsperada) throws InterruptedException {
      assertThat(chegou.await(10, TimeUnit.SECONDS)).as("requisição na barreira real").isTrue();
      assertThat(emTransacao).isEqualTo(transacaoEsperada);
    }

    int pid() {
      assertThat(pid).isPositive();
      return pid;
    }

    void liberar() {
      liberar.countDown();
    }

    @Override
    public void close() {
      liberar();
      lugar.compareAndSet(this, null);
    }
  }
}
