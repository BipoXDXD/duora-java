package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.CicloDePareamento;
import bipotheking.net.duora.sala.CodigoSala;
import bipotheking.net.duora.sala.EncontroAberto;
import bipotheking.net.duora.sala.EncontrosPrivados;
import bipotheking.net.duora.sala.Fila;
import bipotheking.net.duora.sala.HistoricoDeCenarios;
import bipotheking.net.duora.sala.OcupacaoDeEncontros;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.Idempotencia;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

/** Provas SQL compostas: só fixtures e banco são comuns; cada nó possui seu grafo de serviços. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class TransacoesCompartilhadasTest extends BancoDeTeste {
  @Autowired private HikariDataSource origem;
  @Autowired private ContasDeTeste contas;
  private NoDeServicosJdbcDeTeste a;
  private NoDeServicosJdbcDeTeste b;
  private final java.util.Map<NoDeServicosJdbcDeTeste, java.util.Map<String, Ponto>> pontos =
      new java.util.HashMap<>();

  @BeforeAll
  void abrirGrafos() {
    a = new NoDeServicosJdbcDeTeste(origem, relogio);
    b = new NoDeServicosJdbcDeTeste(origem, relogio);
  }

  @AfterAll
  void fecharGrafos() {
    if (b != null) {
      b.close();
    }
    if (a != null) {
      a.close();
    }
  }

  @BeforeEach
  void limparPontosDeControle() {
    reset(
        a.repositorio(),
        b.repositorio(),
        a.servico(Perfis.class),
        b.servico(Perfis.class),
        a.servico(HistoricoDeCenarios.class),
        b.servico(HistoricoDeCenarios.class));
    pontos.clear();
    a.entrega().esquecer();
    b.entrega().esquecer();
  }

  @Test
  void grafosDeFilaIdempotenciaExclusaoESalasSaoIndependentes() {
    for (Class<?> tipo :
        List.of(
            HikariDataSource.class,
            PlatformTransactionManager.class,
            RepositorioDeSalas.class,
            Fila.class,
            EncontrosPrivados.class,
            HistoricoDeCenarios.class,
            Idempotencia.class,
            ExclusaoDeConta.class,
            CicloDePareamento.class,
            Encontros.class)) {
      if (tipo == HikariDataSource.class) {
        assertThat(a.servico(javax.sql.DataSource.class))
            .isNotSameAs(b.servico(javax.sql.DataSource.class));
      } else {
        assertThat(a.servico(tipo)).isNotSameAs(b.servico(tipo));
      }
    }
    Encontros.Entrada criada = a.salas().criar(Apelido.de("Ana"), Terraco.CENARIO);
    assertThat(b.salas().consultar(Optional.of(criada.token())).voce().nome()).isEqualTo("Ana");
  }

  @Test
  void rollbackDesfazSalaFilaHistoricoEIdempotenciaSemPerderConvite() throws Exception {
    ContaId ana = conta("Ana");
    ContaId bruno = conta("Bruno");
    var convite = privados(a).criar(ana, Optional.of("terraco"), "criar-composto");
    b.servico(Fila.class).entrar(bruno, Optional.empty());
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      doAnswer(
              chamada -> {
                Object resultado = chamada.callRealMethod();
                if (bruno.equals(chamada.getArgument(0))) {
                  tarefa(
                          executor,
                          "leitura-isolada",
                          () -> {
                            assertThat(b.servico(HistoricoDeCenarios.class).jogados(ana)).isEmpty();
                            assertThat(b.servico(HistoricoDeCenarios.class).jogados(bruno))
                                .isEmpty();
                            assertThat(b.servico(Fila.class).estado(bruno)).isPresent();
                            assertThat(
                                    b.servico(AberturaDeEncontro.class)
                                        .criadorDoConvite(convite.convite()))
                                .contains(ana);
                            return null;
                          })
                      .get(10, TimeUnit.SECONDS);
                  throw new IllegalStateException(
                      "falha deliberada antes de concluir idempotência");
                }
                return resultado;
              })
          .when(a.servico(HistoricoDeCenarios.class))
          .registrar(any(ContaId.class), anyString());

      assertThatThrownBy(() -> privados(a).entrar(bruno, convite.convite(), "entrar-composto"))
          .isInstanceOf(IllegalStateException.class)
          .hasMessage("falha deliberada antes de concluir idempotência");
    }

    var anterior = b.encontrosRepo().porId(convite.encontroId()).orElseThrow();
    assertThat(anterior.retrato().participantes()).containsOnlyKeys(Assento.A);
    assertThat(anterior.terminaEm()).isEmpty();
    assertThat(b.servico(Fila.class).estado(bruno)).isPresent();
    assertThat(b.servico(HistoricoDeCenarios.class).jogados(ana)).isEmpty();
    assertThat(b.servico(HistoricoDeCenarios.class).jogados(bruno)).isEmpty();
    assertThat(contar("select count(*) from participante_encontro where conta_id = :conta", bruno))
        .isZero();
    assertThat(
            b.jdbc()
                .sql(
                    "select count(*) from chave_de_idempotencia where escopo = :escopo and chave ="
                        + " 'entrar-composto'")
                .param("escopo", "convite-entrar:" + bruno)
                .query(Integer.class)
                .single())
        .isZero();
    reset(a.servico(HistoricoDeCenarios.class));

    EncontroAberto confirmado = privados(b).entrar(bruno, convite.convite(), "entrar-composto");

    assertThat(confirmado.encontroId()).isEqualTo(convite.encontroId());
    assertThat(a.servico(Fila.class).estado(bruno)).isEmpty();
    assertThat(a.servico(HistoricoDeCenarios.class).jogados(ana)).containsExactly("terraco");
    assertThat(a.servico(HistoricoDeCenarios.class).jogados(bruno)).containsExactly("terraco");
    assertThat(
            a.jdbc()
                .sql(
                    "select count(*) from chave_de_idempotencia where escopo = :escopo and resposta"
                        + " is not null")
                .param("escopo", "convite-entrar:" + bruno)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @ParameterizedTest
  @CsvSource({"false,false", "false,true", "true,false", "true,true"})
  void cicloAceiteExclusaoEVarreduraRespeitamOrdemDeLocks(
      boolean exclusaoPrimeiro, boolean excluirConvidado) throws Exception {
    ContaId ana = conta("Ana");
    ContaId bruno = conta("Bruno");
    ContaId excluida = excluirConvidado ? bruno : ana;
    var convite = privados(a).criar(ana, Optional.of("terraco"), "criar-corrida");
    Encontros.Entrada assento = a.salas().reivindicar(convite.encontroId(), ana);
    b.servico(Fila.class).entrar(bruno, Optional.empty());
    a.entrega().conectar(bruno);
    b.entrega().conectar(bruno);
    CountDownLatch perfilLido = new CountDownLatch(1);
    CountDownLatch seguirAceite = new CountDownLatch(exclusaoPrimeiro ? 1 : 0);
    AtomicBoolean primeiraLeitura = new AtomicBoolean();
    Ponto aceite = observarGuarda(a, "aceite");
    Ponto exclusao = observarGuarda(b, "exclusao");
    Ponto ciclo = observarGuarda(b, "ciclo");
    Ponto varredura = observarGuarda(a, "varredura");
    if (exclusaoPrimeiro) {
      doAnswer(
              chamada -> {
                Object lido = chamada.callRealMethod();
                if (Thread.currentThread().getName().equals("aceite")
                    && bruno.equals(chamada.getArgument(0))
                    && primeiraLeitura.compareAndSet(false, true)) {
                  aceite.pid.set(
                      a.jdbc().sql("select pg_backend_pid()").query(Integer.class).single());
                  aceite.tentou.countDown();
                  perfilLido.countDown();
                  aguardar(seguirAceite);
                }
                return lido;
              })
          .when(a.servico(Perfis.class))
          .publico(any(ContaId.class));
    }
    AtomicInteger pidExclusao = new AtomicInteger();
    CountDownLatch iniciouExclusao = new CountDownLatch(1);
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      Future<?>[] entrada = new Future<?>[1];
      Future<?>[] apagando = new Future<?>[1];
      Future<?>[] rodando = new Future<?>[1];
      Future<?>[] varrendo = new Future<?>[1];
      try {
        a.transacao()
            .executeWithoutResult(status -> {
              a.repositorio().travarEstado();
              entrada[0] =
                  tarefa(
                      executor,
                      "aceite",
                      () -> {
                        try {
                          return privados(a).entrar(bruno, convite.convite(), "entrar-corrida");
                        } catch (ErroDeNegocio recusa) {
                          return recusa.codigo();
                        }
                      });
              if (exclusaoPrimeiro) {
                aguardar(perfilLido);
                apagando[0] =
                    tarefa(
                        executor,
                        "exclusao",
                        () -> {
                          b.transacao()
                              .executeWithoutResult(tx -> {
                                pidExclusao.set(
                                    b.jdbc()
                                        .sql("select pg_backend_pid()")
                                        .query(Integer.class)
                                        .single());
                                iniciouExclusao.countDown();
                                b.servico(ExclusaoDeConta.class).excluir(excluida, true);
                              });
                          return null;
                        });
                esperarGuarda(exclusao);
                seguirAceite.countDown();
                esperarLockDaRequisicao(aceite.pid, entrada[0], aceite.tentou);
              } else {
                esperarGuarda(aceite);
                apagando[0] =
                    tarefa(
                        executor,
                        "exclusao",
                        () -> {
                          b.transacao()
                              .executeWithoutResult(tx -> {
                                pidExclusao.set(
                                    b.jdbc()
                                        .sql("select pg_backend_pid()")
                                        .query(Integer.class)
                                        .single());
                                iniciouExclusao.countDown();
                                b.servico(ExclusaoDeConta.class).excluir(excluida, true);
                              });
                          return null;
                        });
                esperarLockDaRequisicao(pidExclusao, apagando[0], iniciouExclusao);
              }
              rodando[0] =
                  tarefa(
                      executor,
                      "ciclo",
                      () -> {
                        b.servico(CicloDePareamento.class).executar();
                        return null;
                      });
              esperarGuarda(ciclo);
              assertThat(travouFila(ciclo.pid.get())).isFalse();
              varrendo[0] =
                  tarefa(
                      executor,
                      "varredura",
                      () -> {
                        a.salas().varrer();
                        return null;
                      });
              esperarGuarda(varredura);
            });
      } finally {
        seguirAceite.countDown();
      }
      Object resultado = entrada[0].get(20, TimeUnit.SECONDS);
      apagando[0].get(20, TimeUnit.SECONDS);
      rodando[0].get(20, TimeUnit.SECONDS);
      varrendo[0].get(20, TimeUnit.SECONDS);
      if (exclusaoPrimeiro) {
        assertThat(resultado)
            .isEqualTo(
                excluirConvidado ? CodigoSala.PERFIL_INCOMPLETO : CodigoSala.CONVITE_INVALIDO);
      } else {
        assertThat(resultado).isInstanceOf(EncontroAberto.class);
        assertThat(privados(b).entrar(bruno, convite.convite(), "entrar-corrida").encontroId())
            .isEqualTo(convite.encontroId());
      }
    }
    assertThat(b.servico(AberturaDeEncontro.class).encontroAtivoDe(excluida)).isEmpty();
    assertThat(b.servico(HistoricoDeCenarios.class).jogados(excluida)).isEmpty();
    assertThat(b.servico(Fila.class).estado(excluida)).isEmpty();
    assertThat(
            contar("select count(*) from participante_encontro where conta_id = :conta", excluida))
        .isZero();
    assertThat(
            b.jdbc()
                .sql(
                    "select count(*) from chave_de_idempotencia where escopo = :escopo and chave ="
                        + " 'entrar-corrida' and resposta is not null")
                .param("escopo", "convite-entrar:" + bruno)
                .query(Integer.class)
                .single())
        .isEqualTo(exclusaoPrimeiro ? 0 : 1);
    assertThatThrownBy(() -> privados(a).entrar(bruno, convite.convite(), "nova-tentativa"))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro ->
                assertThat(erro.codigo())
                    .isEqualTo(
                        excluirConvidado
                            ? CodigoSala.PERFIL_INCOMPLETO
                            : CodigoSala.CONVITE_INVALIDO));
    var estado = a.encontrosRepo().porId(convite.encontroId()).orElseThrow();
    if (exclusaoPrimeiro && excluirConvidado) {
      // Bruno ainda não pertence ao encontro. O GET de Ana continua com 200; só o aceite dele é
      // recusado.
      assertThat(estado.encerradoEm()).isEmpty();
      assertThat(estado.motivo()).isEmpty();
      assertThat(estado.retrato().participantes()).containsOnlyKeys(Assento.A);
      assertThat(estado.terminaEm()).isEmpty();
      assertThat(estado.conviteResumo()).isPresent();
      assertThat(b.servico(AberturaDeEncontro.class).criadorDoConvite(convite.convite()))
          .contains(ana);
      assertThat(b.servico(AberturaDeEncontro.class).encontroAtivoDe(ana))
          .contains(convite.encontroId());
      assertThat(b.servico(HistoricoDeCenarios.class).jogados(ana)).isEmpty();
      assertThat(b.salas().consultar(ana).orElseThrow().fase()).isEqualTo("AGUARDANDO_PAR");
      assertThat(b.salas().consultar(ana).orElseThrow().convite()).isEqualTo(convite.convite());
      assertThat(
              contar(
                  "select count(*) from participante_encontro where conta_id = :conta and ativo",
                  ana))
          .isEqualTo(1);

      ContaId carla = conta("Carla");
      EncontroAberto aceito = privados(b).entrar(carla, convite.convite(), "terceira-conta");
      assertThat(aceito.encontroId()).isEqualTo(convite.encontroId());
      assertThat(aceito.a()).isEqualTo(ana);
      assertThat(aceito.b()).isEqualTo(carla);
      assertThat(
              a.encontrosRepo()
                  .porId(convite.encontroId())
                  .orElseThrow()
                  .retrato()
                  .participantes()
                  .get(Assento.B)
                  .conta())
          .isEqualTo(carla);
      assertThat(
              contar("select count(*) from participante_encontro where conta_id = :conta", bruno))
          .isZero();
    } else {
      // Criador excluído, ou convidado já reservado: encontro encerrado, convite limpo e GET da
      // conta vazio.
      assertThat(estado.encerradoEm()).isPresent();
      assertThat(estado.conviteResumo()).isEmpty();
      assertThat(estado.motivo()).contains("CONTA_EXCLUIDA");
      assertThat(
              b.jdbc()
                  .sql(
                      "select count(*) from participante_encontro where encontro_id = :id and ativo")
                  .param("id", java.util.UUID.fromString(convite.encontroId()))
                  .query(Integer.class)
                  .single())
          .isZero();
      assertThatThrownBy(() -> b.salas().consultar(Optional.of(assento.token())))
          .isInstanceOfSatisfying(
              ErroApi.class, erro -> assertThat(erro.codigo()).isEqualTo(Codigo.SALA_INEXISTENTE));
      assertThat(b.salas().consultar(ana)).isEmpty();
    }
  }

  @Test
  void doisVarredoresRedigemEApagamAMesmaSalaIdempotentemente() throws Exception {
    Encontros.Entrada ana = a.salas().criar(Apelido.de("Ana"), Terraco.CENARIO);
    Encontros.Entrada bruno = b.salas().entrar(ana.visao().convite(), Apelido.de("Bruno"));
    relogio.avancar(Duration.ofMinutes(30));
    simultaneamente(
        () -> {
          a.salas().varrer();
          return null;
        },
        () -> {
          b.salas().varrer();
          return null;
        });
    var lapide = b.repositorio().todas().getFirst();
    assertThat(lapide.conteudo()).isNull();
    assertThat(lapide.convite()).isNull();
    assertThat(lapide.assentosEmitidos()).hasSize(2);
    assertThatThrownBy(() -> a.salas().consultar(Optional.of(bruno.token())))
        .isInstanceOfSatisfying(
            ErroApi.class, erro -> assertThat(erro.codigo()).isEqualTo(Codigo.SALA_ENCERRADA));
    relogio.avancar(Duration.ofMinutes(5));
    simultaneamente(
        () -> {
          b.salas().varrer();
          return null;
        },
        () -> {
          a.salas().varrer();
          return null;
        });
    assertThat(a.repositorio().todas()).isEmpty();
    assertThat(b.jdbc().sql("select count(*) from sala_assento").query(Integer.class).single())
        .isZero();
  }

  @Test
  void mesmaContaDisputadaPorDoisServicosAbreUmEncontro() throws Exception {
    ContaId ana = conta("Ana");
    var resultados = simultaneamente(() -> criarOuRecusa(a, ana), () -> criarOuRecusa(b, ana));
    assertThat(resultados).filteredOn(CodigoSala.JA_EM_ENCONTRO::equals).hasSize(1);
    assertThat(a.encontrosRepo().abertos()).hasSize(1);
    assertThat(
            contar(
                "select count(*) from participante_encontro where conta_id = :conta and ativo",
                ana))
        .isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"ativas-anonimas", "registros-anonimos", "registros-encontros"})
  void cotasSaoRespeitadasNaDisputaEntreDoisPools(String cota) throws Exception {
    String foraDaCota = null;
    if ("registros-anonimos".equals(cota)) {
      foraDaCota =
          a.salas()
              .criarPrivada(contas.criarAtiva().id(), Apelido.de("Outra cota"), Terraco.CENARIO)
              .id();
    } else if ("registros-encontros".equals(cota)) {
      Encontros.Entrada anonima = a.salas().criar(Apelido.de("Outra cota"), Terraco.CENARIO);
      a.salas().sair(Optional.of(anonima.token()));
      foraDaCota = a.repositorio().todas().getFirst().id();
    }
    int anteriores =
        "ativas-anonimas".equals(cota) ? 19 : "registros-anonimos".equals(cota) ? 40 : 39;
    for (int i = 0; i < anteriores; i++) {
      NoDeServicosJdbcDeTeste no = i % 2 == 0 ? a : b;
      if ("registros-encontros".equals(cota)) {
        no.salas().criarPrivada(contas.criarAtiva().id(), Apelido.de("Pessoa"), Terraco.CENARIO);
      } else {
        Encontros.Entrada entrada = no.salas().criar(Apelido.de("Pessoa"), Terraco.CENARIO);
        if ("registros-anonimos".equals(cota)) {
          no.salas().sair(Optional.of(entrada.token()));
        }
      }
    }
    ContaId contaA = contas.criarAtiva().id();
    ContaId contaB = contas.criarAtiva().id();
    var resultados =
        simultaneamente(() -> criarNaCota(a, cota, contaA), () -> criarNaCota(b, cota, contaB));
    if ("registros-anonimos".equals(cota)) {
      assertThat(resultados).doesNotContain(Codigo.LIMITE_SALAS);
      assertThat(b.repositorio().todas().stream().filter(r -> !r.deContas())).hasSize(40);
      assertThat(
              a.repositorio().todas().stream()
                  .filter(r -> !r.deContas() && r.encerradaEm() == null))
          .hasSize(2);
    } else {
      assertThat(resultados).filteredOn(Codigo.LIMITE_SALAS::equals).hasSize(1);
      if ("registros-encontros".equals(cota)) {
        assertThat(b.encontrosRepo().abertos()).hasSize(40);
      } else {
        assertThat(b.repositorio().todas().stream().filter(r -> !r.deContas())).hasSize(20);
      }
    }
    if ("registros-anonimos".equals(cota)) {
      assertThat(a.encontrosRepo().porId(foraDaCota)).isPresent();
    } else if (foraDaCota != null) {
      assertThat(a.repositorio().porId(foraDaCota)).isPresent();
    }
  }

  @Test
  void armazenamentoNaoTransformaDezEncontrosEmTetoDuro() {
    for (int i = 0; i < 11; i++) {
      a.salas()
          .criarPareada(
              contas.criarAtiva().id(),
              Apelido.de("Pessoa A"),
              contas.criarAtiva().id(),
              Apelido.de("Pessoa B"),
              Terraco.CENARIO);
    }

    assertThat(b.servico(OcupacaoDeEncontros.class).ativos()).isEqualTo(11);
    assertThat(b.encontrosRepo().abertos()).hasSize(11);
  }

  private Object criarNaCota(NoDeServicosJdbcDeTeste no, String cota, ContaId conta) {
    try {
      return "registros-encontros".equals(cota)
          ? no.salas().criarPrivada(conta, Apelido.de("Pessoa"), Terraco.CENARIO)
          : no.salas().criar(Apelido.de("Pessoa"), Terraco.CENARIO);
    } catch (ErroApi recusa) {
      return recusa.codigo();
    }
  }

  private Object criarOuRecusa(NoDeServicosJdbcDeTeste no, ContaId conta) {
    try {
      return privados(no).criar(conta, Optional.of("terraco"), null);
    } catch (ErroDeNegocio recusa) {
      return recusa.codigo();
    }
  }

  private ContaId conta(String apelido) {
    return contas.criar(apelido, LocalDate.of(1990, 1, 1)).id();
  }

  private static EncontrosPrivados privados(NoDeServicosJdbcDeTeste no) {
    return no.servico(EncontrosPrivados.class);
  }

  private int contar(String sql, ContaId conta) {
    return jdbc.sql(sql).param("conta", conta.valor()).query(Integer.class).single();
  }

  private record Ponto(AtomicInteger pid, CountDownLatch tentou) {}

  private Ponto observarGuarda(NoDeServicosJdbcDeTeste no, String nome) {
    Ponto ponto = new Ponto(new AtomicInteger(), new CountDownLatch(1));
    java.util.Map<String, Ponto> observados =
        pontos.computeIfAbsent(no, ignorado -> new java.util.concurrent.ConcurrentHashMap<>());
    observados.put(nome, ponto);
    doAnswer(
            chamada -> {
              Ponto atual = observados.get(Thread.currentThread().getName());
              if (atual != null) {
                atual.pid.set(
                    no.jdbc().sql("select pg_backend_pid()").query(Integer.class).single());
                atual.tentou.countDown();
              }
              return chamada.callRealMethod();
            })
        .when(no.repositorio())
        .travarEstado();
    return ponto;
  }

  private void esperarGuarda(Ponto ponto) {
    esperarLockDaRequisicao(ponto.pid, null, ponto.tentou);
  }

  private void esperarLockDaRequisicao(
      AtomicInteger pid, Future<?> requisicao, CountDownLatch tentou) {
    aguardar(tentou);
    long prazo = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (System.nanoTime() < prazo) {
      boolean bloqueada =
          jdbc.sql(
                  "select exists(select 1 from pg_stat_activity where pid = :pid and"
                      + " wait_event_type = 'Lock')")
              .param("pid", pid.get())
              .query(Boolean.class)
              .single();
      if (bloqueada) {
        return;
      }
      if (requisicao != null && requisicao.isDone()) {
        throw new AssertionError("Requisição terminou antes da disputa observável");
      }
      Thread.onSpinWait();
    }
    throw new AssertionError("Requisição não esperou lock PostgreSQL");
  }

  private boolean travouFila(int pid) {
    return jdbc.sql(
            "select exists(select 1 from pg_locks where pid = :pid and relation ="
                + " 'fila_espera'::regclass and mode in ('RowShareLock', 'RowExclusiveLock'))")
        .param("pid", pid)
        .query(Boolean.class)
        .single();
  }

  private static void aguardar(CountDownLatch barreira) {
    try {
      assertThat(barreira.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException interrompida) {
      Thread.currentThread().interrupt();
      throw new AssertionError(interrompida);
    }
  }

  private static <T> Future<T> tarefa(ExecutorService executor, String nome, Callable<T> chamada) {
    return executor.submit(() -> {
      Thread.currentThread().setName(nome);
      return chamada.call();
    });
  }

  private static List<Object> simultaneamente(Callable<Object> primeira, Callable<Object> segunda)
      throws Exception {
    CountDownLatch prontas = new CountDownLatch(2);
    CountDownLatch largada = new CountDownLatch(1);
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      Future<Object> um =
          tarefa(
              executor,
              "concorrente-a",
              () -> {
                prontas.countDown();
                aguardar(largada);
                return primeira.call();
              });
      Future<Object> outro =
          tarefa(
              executor,
              "concorrente-b",
              () -> {
                prontas.countDown();
                aguardar(largada);
                return segunda.call();
              });
      aguardar(prontas);
      largada.countDown();
      return java.util.Arrays.asList(um.get(20, TimeUnit.SECONDS), outro.get(20, TimeUnit.SECONDS));
    }
  }
}
