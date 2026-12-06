package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.dominio.Resposta;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.Idempotencia;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** Sessão atual autoriza efeito e replay; uma intenção nova só toma S depois de A/R. */
@Import(EncontrosDeTeste.class)
class DecisaoConcorrenciaDeSessaoTest extends BancoDeTeste {

  private static final long PORTAO = 603005001L;
  private static final Duration ESPERA = Duration.ofSeconds(10);
  private static final String CHAVE = "decisao-f3-atual";

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private Sessoes sessoes;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private EntregaEspia espia;
  @Autowired private TransactionTemplate transacao;
  @Autowired private DataSource dataSource;
  @MockitoSpyBean private Decisoes decisoes;
  @MockitoSpyBean private Idempotencia idempotencia;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void exclusaoContraRespostaNaoInverteSessaoEA() throws Exception {
    ContaDeTeste ana = conta("Ana");
    String encontroId = encerrar(ana, conta("Bia"));
    SessaoAtiva sessao = sessao(ana);
    jdbc.sql("delete from evento_conta").update();
    criarPortaoDaExclusao(ana);
    AtomicInteger pidExclusao = new AtomicInteger();
    try (var executor = Executors.newFixedThreadPool(2);
        Connection portao = dataSource.getConnection()) {
      portao.setAutoCommit(false);
      int pidPortao;
      try (var comando = portao.createStatement()) {
        comando.execute("select pg_advisory_xact_lock(" + PORTAO + ")");
        try (var resultado = comando.executeQuery("select pg_backend_pid()")) {
          assertThat(resultado.next()).isTrue();
          pidPortao = resultado.getInt(1);
        }
      }
      var apagando =
          executor.submit(() ->
              resultado(() ->
                  transacao.executeWithoutResult(_ -> {
                    pidExclusao.set(
                        jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
                    jdbc.sql("set local statement_timeout = '15s'").update();
                    exclusao.excluir(ana.id(), true);
                  })));
      await().atMost(ESPERA).until(() -> apagando.isDone() || espera(pidExclusao.get(), pidPortao));
      assertThat(espera(pidExclusao.get(), pidPortao))
          .as("exclusão real já tem A/R e espera o portão antes de apagar sessões")
          .isTrue();

      var respondendo =
          executor.submit(
              () -> resultado(() -> decisoes.responder(sessao, encontroId, Resposta.SIM, CHAVE)));
      await()
          .atMost(ESPERA)
          .until(() -> respondendo.isDone() || pidEsperando(pidExclusao.get()) != 0);
      int pidResposta = pidEsperando(pidExclusao.get());
      assertThat(pidResposta).as("a resposta real espera A da exclusão").isNotZero();
      assertThat(pidResposta).isNotEqualTo(pidExclusao.get()).isNotEqualTo(pidPortao);

      portao.commit();
      Optional<RuntimeException> erroExclusao = apagando.get(20, TimeUnit.SECONDS);
      Optional<RuntimeException> erroResposta = respondendo.get(20, TimeUnit.SECONDS);
      assertThat(sqlState(erroExclusao))
          .as("exclusão sem deadlock PostgreSQL")
          .isNotEqualTo(Optional.of("40P01"));
      assertThat(sqlState(erroResposta))
          .as("decisão sem deadlock PostgreSQL")
          .isNotEqualTo(Optional.of("40P01"));
      assertThat(erroExclusao).as("a exclusão confirma").isEmpty();
      assertThat(erroResposta)
          .as("a decisão perde sessão ou contexto após o commit da exclusão")
          .hasValueSatisfying(erro -> assertThat(erro).isInstanceOf(ErroDeNegocio.class));
    } finally {
      removerPortaoDaExclusao();
    }
    assertThat(
            jdbc.sql("select estado from conta where id=:id")
                .param("id", ana.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("EXCLUIDA");
    assertThat(contar("select count(*) from sessao where conta_id=:id", ana.id().valor())).isZero();
    assertThat(
            contar(
                "select count(*) from decisao_encontro where encontro_id=:id",
                UUID.fromString(encontroId)))
        .isZero();
    assertThat(
            jdbc.sql("select count(*) from chave_de_idempotencia where chave=:chave")
                .param("chave", CHAVE)
                .query(Long.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql("select count(*) from evento_conta where nome='conexao.criada'")
                .query(Long.class)
                .single())
        .isZero();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void sessaoRevogadaRecusaDecisaoNovaEReplay(boolean replay) throws Exception {
    ContaDeTeste ana = conta("Ana");
    String encontroId = encerrar(ana, conta("Bia"));
    if (replay) {
      responder(ana, encontroId, CHAVE).andExpect(status().isOk());
    }
    long decisoesAntes = contarDecisoes();
    long eventosAntes = contarEventos();
    // O interceptor já autenticou; o commit do logout precede a autorização da fachada.
    antesDaFachada(() -> sessoes.sair(ana.id(), token(ana)));

    responder(ana, encontroId, CHAVE)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"))
        .andExpect(jsonPath("$.registrada").doesNotExist());
    assertThat(contarDecisoes()).isEqualTo(decisoesAntes);
    assertThat(contarEventos()).isEqualTo(eventosAntes);
  }

  @ParameterizedTest
  @CsvSource({
    "SUSPENSA,CONTA_INDISPONIVEL,403",
    "PENDENTE,CADASTRO_INCOMPLETO,403",
    "EXPIRADA,NAO_AUTENTICADO,401"
  })
  void sessaoRevogadaNaoTrocaErroPorConteudoIdempotente(String estado, String codigo, int status)
      throws Exception {
    ContaDeTeste ana = conta("Ana");
    String encontroId = encerrar(ana, conta("Bia"));
    responder(ana, encontroId, CHAVE).andExpect(status().isOk());
    long decisoesAntes = contarDecisoes();
    long eventosAntes = contarEventos();
    antesDaFachada(() -> {
      if (estado.equals("EXPIRADA")) {
        relogio.avancar(Duration.ofDays(30));
      } else {
        jdbc.sql("update conta set estado=:estado where id=:id")
            .param("estado", estado)
            .param("id", ana.id().valor())
            .update();
      }
    });

    responder(ana, encontroId, CHAVE)
        .andExpect(status().is(status))
        .andExpect(jsonPath("$.codigo").value(codigo))
        .andExpect(jsonPath("$.registrada").doesNotExist());
    assertThat(contarDecisoes()).isEqualTo(decisoesAntes);
    assertThat(contarEventos()).isEqualTo(eventosAntes);
  }

  @Test
  void replayJaAutorizadoPodeConcluirEnquantoLogoutConfirma() throws Exception {
    ContaDeTeste ana = conta("Ana");
    String encontroId = encerrar(ana, conta("Bia"));
    byte[] primeira =
        responder(ana, encontroId, CHAVE)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    // A autorização da fachada precede este limite: não se promete retirar resposta em voo.
    doAnswer(
            invocacao -> {
              sessoes.sair(ana.id(), token(ana));
              return invocacao.callRealMethod();
            })
        .when(idempotencia)
        .executar(
            anyString(),
            nullable(String.class),
            anyString(),
            eq(Decisoes.RespostaRegistrada.class),
            any());

    byte[] replay =
        responder(ana, encontroId, CHAVE)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(replay).isEqualTo(primeira);
    assertThat(sessoes.validar(token(ana), OrigemDeTeste.LOCAL)).isEmpty();
    assertThat(contarDecisoes()).isOne();
  }

  @Test
  void rollbackDaRespostaNaoGuardaDecisaoIdempotenciaOuEvento() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encerrar(ana, bia);
    responder(ana, encontroId, "decisao-f3-primeira").andExpect(status().isOk());
    jdbc.sql("delete from evento_conta").update();
    espia.esquecer();
    jdbc.sql(
            """
            create function f3_falhar_conexao() returns trigger language plpgsql as $$
            begin
              if new.nome = 'conexao.criada' then raise exception 'f3 rollback da resposta'; end if;
              return new;
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger f3_falhar_conexao before insert on evento_conta
            for each row execute function f3_falhar_conexao()
            """)
        .update();
    try {
      assertThatThrownBy(() -> decisoes.responder(sessao(bia), encontroId, Resposta.SIM, CHAVE))
          .isInstanceOf(RuntimeException.class);
      assertThat(contarDecisoes()).isOne();
      assertThat(jdbc.sql("select count(*) from conexao").query(Long.class).single()).isZero();
      assertThat(
              jdbc.sql("select count(*) from chave_de_idempotencia where chave=:chave")
                  .param("chave", CHAVE)
                  .query(Long.class)
                  .single())
          .isZero();
      assertThat(contarEventos()).isZero();
      assertThat(espia.acordadas()).isEmpty();
    } finally {
      jdbc.sql("drop trigger if exists f3_falhar_conexao on evento_conta").update();
      jdbc.sql("drop function if exists f3_falhar_conexao()").update();
    }
    responder(bia, encontroId, CHAVE).andExpect(status().isOk());
    assertThat(contarDecisoes()).isEqualTo(2);
    assertThat(jdbc.sql("select count(*) from conexao").query(Long.class).single()).isOne();
    assertThat(contarEventos()).isEqualTo(2);
  }

  private void antesDaFachada(Runnable antes) {
    doAnswer(
            invocacao -> {
              antes.run();
              return invocacao.callRealMethod();
            })
        .when(decisoes)
        .responder(
            any(SessaoAtiva.class), anyString(), any(Resposta.class), nullable(String.class));
  }

  private void criarPortaoDaExclusao(ContaDeTeste conta) {
    jdbc.sql(
            """
            create function f3_pausar_exclusao() returns trigger language plpgsql as $$
            begin
            """
                + " if old.conta_id='"
                + conta.id().valor()
                + "'::uuid then"
                + " perform pg_advisory_xact_lock("
                + PORTAO
                + "); end if;"
                + " return old; end $$")
        .update();
    jdbc.sql(
            """
            create trigger f3_pausar_exclusao before delete on participante_encontro
            for each row execute function f3_pausar_exclusao()
            """)
        .update();
  }

  private void removerPortaoDaExclusao() {
    jdbc.sql("drop trigger if exists f3_pausar_exclusao on participante_encontro").update();
    jdbc.sql("drop function if exists f3_pausar_exclusao()").update();
  }

  private boolean espera(int pid, int bloqueador) {
    return jdbc.sql("select :bloqueador=any(pg_blocking_pids(:pid))")
        .param("bloqueador", bloqueador)
        .param("pid", pid)
        .query(Boolean.class)
        .single();
  }

  private int pidEsperando(int bloqueador) {
    return jdbc.sql(
            """
            select pid from pg_stat_activity where datname=current_database()
              and :bloqueador=any(pg_blocking_pids(pid))
            """)
        .param("bloqueador", bloqueador)
        .query(Integer.class)
        .optional()
        .orElse(0);
  }

  private static Optional<RuntimeException> resultado(Runnable operacao) {
    try {
      operacao.run();
      return Optional.empty();
    } catch (RuntimeException erro) {
      return Optional.of(erro);
    }
  }

  private static Optional<String> sqlState(Optional<RuntimeException> erro) {
    Throwable causa = erro.orElse(null);
    while (causa != null) {
      if (causa instanceof SQLException sql) {
        return Optional.ofNullable(sql.getSQLState());
      }
      causa = causa.getCause();
    }
    return Optional.empty();
  }

  private SessaoAtiva sessao(ContaDeTeste conta) {
    return sessoes.validar(token(conta), OrigemDeTeste.LOCAL).orElseThrow();
  }

  private ResultActions responder(ContaDeTeste conta, String encontro, String chave)
      throws Exception {
    return mvc.perform(
        post("/api/encontros/" + encontro + "/decisao")
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", chave)
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"resposta\":\"SIM\"}"));
  }

  private String encerrar(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String id = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", "pedir-" + id)
                .cookie(cookie(ana)))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar/resposta")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isNoContent());
    return id;
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, LocalDate.of(1995, 3, 1));
  }

  private static String token(ContaDeTeste conta) {
    return conta.cookie().split("=", 2)[1];
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", token(conta));
  }

  private long contar(String sql, UUID id) {
    return jdbc.sql(sql).param("id", id).query(Long.class).single();
  }

  private long contarDecisoes() {
    return jdbc.sql("select count(*) from decisao_encontro").query(Long.class).single();
  }

  private long contarEventos() {
    return jdbc.sql("select count(*) from evento_conta").query(Long.class).single();
  }
}
