package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import bipotheking.net.duora.conexao.dominio.LimpezaDeConversa;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.conta.dominio.RepositorioDeContas;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

class RetencaoDeConversaTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private Conexoes conexoes;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private List<PoliticaDeRetencao> politicas;
  @Autowired private TransactionTemplate transacao;
  @Autowired private LimpezaDeConversa limpeza;
  @Autowired private EntityManager entidades;
  @MockitoSpyBean private RepositorioDeContas repositorioDeContas;

  @AfterEach
  void restaurarRepositorio() {
    reset(repositorioDeContas);
  }

  @Test
  void retencao29e30DiasELote1001() {
    PoliticaDeRetencao politica = politica();
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID desfeita = conectar(ana, bia);
    inserirMensagens(desfeita, ana, 1001);
    conexoes.desfazer(desfeita, ana.id());
    UUID ativa = conectar(ana, bia);
    inserirMensagens(ativa, bia, 1);

    relogio.avancar(Duration.ofDays(29));
    assertThat(politica.tamanho()).isZero();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    relogio.avancar(Duration.ofDays(1));
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(contar()).isEqualTo(1002);
    relogio.avancar(Duration.ofSeconds(1));
    assertThat(politica.tamanho()).isEqualTo(1001);
    Integer primeiroLote =
        transacao.execute(
            _ -> limpeza.apagarExpiradas(relogio.instant().minus(politica.prazo()), 1000));
    assertThat(primeiroLote).isEqualTo(1000);
    assertThat(politica.tamanho()).isOne();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isOne();
    assertThat(contar()).isOne();
    assertThat(politica.tamanho()).isZero();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isZero();
    assertThat(
            jdbc.sql("select count(*) from conexao where id = :id")
                .param("id", desfeita)
                .query(Long.class)
                .single())
        .isOne();
  }

  @Test
  void exclusaoApagaApenasMensagensDoAutor() {
    politica();
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    inserirMensagens(conexao, ana, 2);
    inserirMensagens(conexao, bia, 1);

    exclusao.excluir(ana.id(), true);

    assertThat(contar()).isOne();
    assertThat(jdbc.sql("select autor from mensagem_conexao").query(UUID.class).list())
        .containsExactly(bia.id().valor());
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", ana.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("EXCLUIDA");
  }

  @Test
  void falhaDepoisDoGanchoRestauraMensagensEConexao() {
    politica();
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    inserirMensagens(conexao, ana, 1);

    assertThatThrownBy(() ->
            transacao.executeWithoutResult(_ -> {
              exclusao.excluir(ana.id(), true);
              throw new IllegalStateException("falha posterior ao gancho");
            }))
        .isInstanceOf(IllegalStateException.class);

    assertThat(contar()).isOne();
    assertThat(conexoes.ativaPorId(conexao, ana.id())).isPresent();
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", ana.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("ATIVA");
  }

  @Test
  void exclusaoEsperaConexaoDesfeitaAntesDeApagarMensagens() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    inserirMensagens(conexao, ana, 1);
    conexoes.desfazer(conexao, ana.id());
    CountDownLatch segurouConexao = new CountDownLatch(1);
    CountDownLatch liberarConexao = new CountDownLatch(1);
    CountDownLatch iniciouExclusao = new CountDownLatch(1);
    AtomicInteger holder = new AtomicInteger();
    AtomicInteger pidExclusao = new AtomicInteger();
    doAnswer(
            chamada -> {
              pidExclusao.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
              iniciouExclusao.countDown();
              return chamada.callRealMethod();
            })
        .when(repositorioDeContas)
        .porId(ana.id());

    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var segurando =
          executor.submit(() ->
              transacao.executeWithoutResult(_ -> {
                holder.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
                jdbc.sql("select id from conexao where id = :id for update")
                    .param("id", conexao)
                    .query(UUID.class)
                    .single();
                segurouConexao.countDown();
                aguardar(liberarConexao);
              }));
      try {
        aguardar(segurouConexao);
        var excluindo = executor.submit(() -> exclusao.excluir(ana.id(), true));
        aguardar(iniciouExclusao);
        aguardarConexaoTravada(holder.get(), pidExclusao.get(), excluindo);
        assertThat(
                jdbc.sql(
                        """
                        select count(*) from pg_locks
                        where pid = :pid and relation = 'mensagem_conexao'::regclass
                          and mode = 'RowExclusiveLock' and granted
                        """)
                    .param("pid", pidExclusao.get())
                    .query(Long.class)
                    .single())
            .as("a exclusão espera C antes de iniciar DELETE em D")
            .isZero();
        liberarConexao.countDown();
        excluindo.get(20, TimeUnit.SECONDS);
        segurando.get(20, TimeUnit.SECONDS);
      } finally {
        liberarConexao.countDown();
      }
    }
    assertThat(contar()).isZero();
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", ana.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("EXCLUIDA");
  }

  private void aguardarConexaoTravada(int holder, int pidExclusao, Future<?> exclusao)
      throws InterruptedException {
    Instant limite = Instant.now().plusSeconds(10);
    while (Instant.now().isBefore(limite)) {
      boolean esperando =
          jdbc.sql("select :holder = any(pg_blocking_pids(:pid))")
              .param("holder", holder)
              .param("pid", pidExclusao)
              .query(Boolean.class)
              .single();
      if (esperando) {
        return;
      }
      assertThat(exclusao.isDone())
          .as("exclusão não pode concluir enquanto C desfeita está travada")
          .isFalse();
      TimeUnit.MILLISECONDS.sleep(20);
    }
    throw new AssertionError("Exclusão não esperou a conexão desfeita no PostgreSQL");
  }

  @Test
  void bulkNaoRessuscitaConteudo() {
    politica();
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    inserirMensagens(conexao, ana, 1);
    conexoes.desfazer(conexao, ana.id());
    relogio.avancar(Duration.ofDays(31));

    transacao.executeWithoutResult(_ -> {
      Object antiga =
          entidades
              .createQuery("select m from MensagemConexaoEntity m where m.conexaoId = :id")
              .setParameter("id", conexao)
              .getSingleResult();
      assertThat(limpeza.apagarExpiradas(relogio.instant().minus(Duration.ofDays(30)), 1000))
          .isOne();
      Object mensagemId = Objects.requireNonNull(ReflectionTestUtils.getField(antiga, "id"));
      assertThat(entidades.find(antiga.getClass(), mensagemId))
          .as("bulk não deixa fonte no cache JPA")
          .isNull();
      entidades.flush();
    });
    assertThat(contar()).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"SUSPENSA", "BANIDA"})
  void exclusaoPreservaCasERestauraGanchos(String estadoConcorrente) throws Exception {
    politica();
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    inserirMensagens(conexao, ana, 1);
    CountDownLatch chegouAoCas = new CountDownLatch(1);
    CountDownLatch prosseguir = new CountDownLatch(1);
    doAnswer(
            chamada -> {
              chegouAoCas.countDown();
              aguardar(prosseguir);
              return chamada.callRealMethod();
            })
        .when(repositorioDeContas)
        .excluir(eq(ana.id()), any(Instant.class));

    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var excluindo = executor.submit(() -> exclusao.excluir(ana.id(), true));
      try {
        aguardar(chegouAoCas);
        assertThat(
                jdbc.sql("update conta set estado = :estado where id = :id")
                    .param("estado", estadoConcorrente)
                    .param("id", ana.id().valor())
                    .update())
            .isOne();
        prosseguir.countDown();
        assertThatThrownBy(() -> excluindo.get(20, TimeUnit.SECONDS))
            .hasRootCauseInstanceOf(ErroDeNegocio.class);
      } finally {
        prosseguir.countDown();
      }
    }
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", ana.id().valor())
                .query(String.class)
                .single())
        .isEqualTo(estadoConcorrente);
    assertThat(contar()).as("gancho de chat participa do rollback do CAS").isOne();
    assertThat(
            jdbc.sql("select count(*) from conexao where id = :id and desfeita_em is null")
                .param("id", conexao)
                .query(Long.class)
                .single())
        .isOne();
    assertThat(jdbc.sql("select count(*) from evento_conta").query(Long.class).single()).isZero();
  }

  @Test
  void exclusaoPreservaCasEImpedeNovoEnvio() throws Exception {
    politica();
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    inserirMensagens(conexao, ana, 1);
    CountDownLatch chegouAoCas = new CountDownLatch(1);
    CountDownLatch prosseguir = new CountDownLatch(1);
    AtomicInteger holder = new AtomicInteger();
    doAnswer(
            chamada -> {
              holder.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
              chegouAoCas.countDown();
              aguardar(prosseguir);
              return chamada.callRealMethod();
            })
        .when(repositorioDeContas)
        .excluir(eq(ana.id()), any(Instant.class));

    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var excluindo = executor.submit(() -> exclusao.excluir(ana.id(), true));
      try {
        aguardar(chegouAoCas);
        var enviando =
            executor.submit(() ->
                mvc.perform(
                        post("/api/conexoes/{id}/mensagens", conexao)
                            .cookie(cookie(bia))
                            .header(MesmaOrigem.CABECALHO, "1")
                            .header("Idempotency-Key", "envio-durante-exclusao")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"texto\":\"tardia\"}"))
                    .andReturn()
                    .getResponse()
                    .getStatus());
        aguardarTrava(holder.get());
        prosseguir.countDown();
        excluindo.get(20, TimeUnit.SECONDS);
        assertThat(enviando.get(20, TimeUnit.SECONDS)).isEqualTo(404);
      } finally {
        prosseguir.countDown();
      }
    }
    assertThat(contar()).isZero();
    assertThat(
            jdbc.sql("select count(*) from evento_conta where nome = 'chat.conexao.mensagem'")
                .query(Long.class)
                .single())
        .isZero();
  }

  private void aguardarTrava(int holder) throws InterruptedException {
    Instant limite = Instant.now().plusSeconds(10);
    while (Instant.now().isBefore(limite)) {
      boolean esperando =
          jdbc.sql(
                  """
                  select exists (select 1 from pg_locks l
                    where l.locktype = 'advisory' and not l.granted
                      and :holder = any(pg_blocking_pids(l.pid)))
                  """)
              .param("holder", holder)
              .query(Boolean.class)
              .single();
      if (esperando) {
        return;
      }
      TimeUnit.MILLISECONDS.sleep(20);
    }
    throw new AssertionError("O envio não esperou a transação real de exclusão");
  }

  private static void aguardar(CountDownLatch latch) {
    try {
      if (!latch.await(20, TimeUnit.SECONDS)) {
        throw new AssertionError("Barreira de concorrência não foi alcançada");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }

  private PoliticaDeRetencao politica() {
    var encontrada =
        politicas.stream().filter(p -> p.nome().equals("conversa-desfeita")).findFirst();
    assertThat(encontrada).as("conversa desfeita tem política independente").isPresent();
    PoliticaDeRetencao politica = encontrada.orElseThrow();
    assertThat(politica.prazo()).isEqualTo(Duration.ofDays(30));
    return politica;
  }

  private UUID conectar(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a.id(), b.id());
    jdbc.sql("insert into conexao (id,conta_menor,conta_maior,criada_em) values (:id,:a,:b,:em)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }

  private void inserirMensagens(UUID conexao, ContaDeTeste autor, int quantidade) {
    jdbc.sql(
            """
            insert into mensagem_conexao (id,conexao_id,autor,tipo,texto,criada_em)
            select gen_random_uuid(),:conexao,:autor,'TEXTO','conteúdo',:em
            from generate_series(1,:quantidade)
            """)
        .param("conexao", conexao)
        .param("autor", autor.id().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .param("quantidade", quantidade)
        .update();
  }

  private long contar() {
    return jdbc.sql("select count(*) from mensagem_conexao").query(Long.class).single();
  }
}
