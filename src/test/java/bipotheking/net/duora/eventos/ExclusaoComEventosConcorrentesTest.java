package bipotheking.net.duora.eventos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.chat.ChatDoEncontro;
import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.nucleo.Origem;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.servlet.http.Cookie;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Interleavings reais entre a exclusão com vários avisos e o chat legado. */
@Import(EncontrosDeTeste.class)
class ExclusaoComEventosConcorrentesTest extends BancoDeTeste {

  private static final long PORTAO = 789034625198L;
  private static final Duration ESPERA = Duration.ofSeconds(10);

  @Autowired private ContasDeTeste contas;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private Conexoes conexoes;
  @Autowired private CanalDeEventos canal;
  @Autowired private EntregaEspia espia;
  @Autowired private ChatDoEncontro chat;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private Sessoes sessoes;
  @Autowired private TransactionTemplate transacao;
  @Autowired private DataSource dataSource;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void exclusaoDeABeACNaoInverteVComChatRealDeBC() throws Exception {
    List<ContaDeTeste> ordenadas =
        List.of(conta("Ana"), conta("Carol"), conta("Bia")).stream()
            .sorted(Comparator.comparing(ContaDeTeste::id, ParDeContas.ORDEM_SEM_SINAL))
            .toList();
    ContaDeTeste a = ordenadas.get(0);
    ContaDeTeste c = ordenadas.get(1);
    ContaDeTeste b = ordenadas.get(2);
    UUID ab = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID ac = UUID.fromString("00000000-0000-0000-0000-000000000002");
    inserir(ab, a.id(), b.id());
    inserir(ac, a.id(), c.id());
    String encontro = pares.parear(b, c);
    mvc.perform(get("/api/encontro").cookie(cookie(b))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(c))).andExpect(status().isOk());
    SessaoAtiva sessao =
        sessoes.validar(b.cookie().split("=", 2)[1], new Origem("127.0.0.1", 0)).orElseThrow();
    jdbc.sql("delete from evento_conta").update();
    espia.esquecer();
    criarPortaoNoInsert(b.id());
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
                    exclusao.excluir(a.id(), true);
                  })));
      await().atMost(ESPERA).until(() -> apagando.isDone() || espera(pidExclusao.get(), pidPortao));
      assertThat(espera(pidExclusao.get(), pidPortao))
          .as("insert para B está no portão PostgreSQL")
          .isTrue();
      var enviando =
          executor.submit(() ->
              resultado(() ->
                  chat.enviarTexto(
                      sessao, "texto concorrente do encontro BC", "chat-bc-concorrente")));
      await()
          .atMost(ESPERA)
          .until(() -> enviando.isDone() || pidChatEsperando(pidExclusao.get()) != 0);
      int pidChat = pidChatEsperando(pidExclusao.get());
      assertThat(pidChat).as("chat real espera a publicação da exclusão").isNotZero();
      assertThat(pidChat).isNotEqualTo(pidExclusao.get()).isNotEqualTo(pidPortao);
      portao.commit();
      assertThat(apagando.get(20, TimeUnit.SECONDS)).as("exclusão confirma sem deadlock").isEmpty();
      assertThat(enviando.get(20, TimeUnit.SECONDS)).as("chat confirma sem deadlock").isEmpty();
    } finally {
      apagarPortao();
    }
    assertThat(conexoes.ativaPorId(ab, b.id())).isEmpty();
    assertThat(conexoes.ativaPorId(ac, c.id())).isEmpty();
    assertThat(
            jdbc.sql("select count(*) from mensagem_encontro where encontro_id = :id")
                .param("id", UUID.fromString(encontro))
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    assertThat(nomes(a.id())).isEmpty();
    assertThat(nomes(b.id()))
        .containsExactlyInAnyOrder("conexao.desfeita", "chat.encontro.mensagem");
    assertThat(nomes(c.id()))
        .containsExactlyInAnyOrder("conexao.desfeita", "chat.encontro.mensagem");
  }

  @Test
  void exclusaoReuneAteDepoisDoCasSemRecriarEventosDaContaExcluida() {
    ContaId a = contas.criarAtiva().id();
    ContaId b = contas.criarAtiva().id();
    inserir(UUID.randomUUID(), a, b);
    transacao.executeWithoutResult(_ -> {
      exclusao.excluir(a, true);
      assertThat(estado(a)).isEqualTo("EXCLUIDA");
      assertThat(nomes(b)).as("avisos aguardam o encerramento da transação inteira").isEmpty();
      canal.publicar(b, evento("conexao.depoisDosGanchos"));
      canal.publicar(a, evento("conexao.contaExcluida"));
      assertThat(nomes(b)).isEmpty();
      assertThat(espia.acordadas()).isEmpty();
    });
    assertThat(nomes(a)).isEmpty();
    assertThat(nomes(b)).containsExactly("conexao.desfeita", "conexao.depoisDosGanchos");
    assertThat(espia.acordadas()).containsExactly(b);
  }

  @Test
  void requiresNewNaoHerdaColetaEOuterRetomaSemVazarNoRollback() {
    ContaId a = contas.criarAtiva().id();
    ContaId b = contas.criarAtiva().id();
    ContaId independente = contas.criarAtiva().id();
    UUID ab = UUID.randomUUID();
    inserir(ab, a, b);
    TransactionTemplate nova = new TransactionTemplate(transacao.getTransactionManager());
    nova.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    transacao.executeWithoutResult(outer -> {
      exclusao.excluir(a, true);
      nova.executeWithoutResult(_ -> {
        canal.publicar(independente, evento("conexao.independente"));
        assertThat(nomes(independente)).containsExactly("conexao.independente");
      });
      assertThat(nomes(b)).as("a coleta da transação externa foi restaurada").isEmpty();
      canal.publicar(b, evento("conexao.outerRetomou"));
      outer.setRollbackOnly();
    });
    assertThat(estado(a)).isEqualTo("ATIVA");
    assertThat(conexoes.ativaPorId(ab, a)).isPresent();
    assertThat(nomes(b)).isEmpty();
    assertThat(nomes(independente)).containsExactly("conexao.independente");
    assertThat(espia.acordadas()).containsExactly(independente);
    transacao.executeWithoutResult(_ -> canal.publicar(a, evento("conexao.depoisRollback")));
    assertThat(nomes(a)).containsExactly("conexao.depoisRollback");
  }

  @Test
  void falhaNaGravacaoFinalDosAvisosReverteExclusaoELiberaColeta() {
    ContaId a = contas.criarAtiva().id();
    ContaId b = contas.criarAtiva().id();
    UUID ab = UUID.randomUUID();
    inserir(ab, a, b);
    jdbc.sql(
            """
            create function teste_portao_eventos_exclusao() returns trigger language plpgsql as $$
            begin raise exception 'falha controlada ao gravar aviso' using errcode = '23514'; end $$
            """)
        .update();
    jdbc.sql(
            "create trigger teste_portao_eventos_exclusao before insert on evento_conta "
                + "for each row when (new.conta_id = '"
                + b.valor()
                + "'::uuid) "
                + "execute function teste_portao_eventos_exclusao()")
        .update();
    try {
      assertThatThrownBy(() -> exclusao.excluir(a, true))
          .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    } finally {
      apagarPortao();
    }
    assertThat(estado(a)).isEqualTo("ATIVA");
    assertThat(conexoes.ativaPorId(ab, a)).isPresent();
    assertThat(nomes(a)).isEmpty();
    assertThat(nomes(b)).isEmpty();
    assertThat(espia.acordadas()).isEmpty();
    assertThat(espia.encerradas()).isEmpty();
    transacao.executeWithoutResult(_ -> canal.publicar(a, evento("conexao.normalNovamente")));
    assertThat(nomes(a)).containsExactly("conexao.normalNovamente");
  }

  private void criarPortaoNoInsert(ContaId b) {
    jdbc.sql(
            """
            create function teste_portao_eventos_exclusao() returns trigger language plpgsql as $$
            begin perform pg_advisory_xact_lock(789034625198); return new; end $$
            """)
        .update();
    jdbc.sql(
            "create trigger teste_portao_eventos_exclusao before insert on evento_conta "
                + "for each row when (new.conta_id = '"
                + b.valor()
                + "'::uuid) "
                + "execute function teste_portao_eventos_exclusao()")
        .update();
  }

  private void apagarPortao() {
    jdbc.sql("drop trigger if exists teste_portao_eventos_exclusao on evento_conta").update();
    jdbc.sql("drop function if exists teste_portao_eventos_exclusao()").update();
  }

  private boolean espera(int pid, int bloqueador) {
    return jdbc.sql("select :bloqueador = any(pg_blocking_pids(:pid))")
        .param("bloqueador", bloqueador)
        .param("pid", pid)
        .query(Boolean.class)
        .single();
  }

  private int pidChatEsperando(int bloqueador) {
    return jdbc.sql(
            """
            select pid from pg_stat_activity where :bloqueador = any(pg_blocking_pids(pid))
              and query like '%pg_advisory_xact_lock(hashtextextended%'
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

  private void inserir(UUID id, ContaId a, ContaId b) {
    ParDeContas par = ParDeContas.de(a, b);
    jdbc.sql("insert into conexao (id,conta_menor,conta_maior,criada_em) values (:id,:a,:b,:em)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
  }

  private List<String> nomes(ContaId conta) {
    return jdbc.sql("select nome from evento_conta where conta_id = :conta order by seq")
        .param("conta", conta.valor())
        .query(String.class)
        .list();
  }

  private String estado(ContaId conta) {
    return jdbc.sql("select estado from conta where id = :id")
        .param("id", conta.valor())
        .query(String.class)
        .single();
  }

  private static Evento evento(String nome) {
    return new Evento(nome, Map.of());
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, LocalDate.of(1995, 3, 1));
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
