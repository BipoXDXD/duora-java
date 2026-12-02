package bipotheking.net.duora.encontro.persistencia;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.ConflitoDePersistencia;
import bipotheking.net.duora.encontro.EncontroGravado;
import bipotheking.net.duora.encontro.RepositorioDeEncontros.Origem;
import bipotheking.net.duora.encontro.RepositorioDeSalas;
import bipotheking.net.duora.encontro.RetratoGravado;
import bipotheking.net.duora.encontro.RetratoGravado.ParticipanteGravado;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Composicao;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Fase;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.sala.CodigoSala;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Contrato PostgreSQL preparado, ainda sem execução autorizada. O adapter é stub e sua exceção não
 * é RED comportamental. A fixture DDL também não prova a migração V80 de produção.
 */
@Execution(ExecutionMode.SAME_THREAD)
class RepositorioDeEncontrosJdbcTest {
  private static final Instant INICIO = Instant.parse("2026-12-01T12:00:00Z");
  private static final ContaId ANA = conta("00000000-0000-4000-8000-000000000001");
  private static final ContaId BIA = conta("00000000-0000-4000-8000-000000000002");
  private static final ContaId CAIO = conta("00000000-0000-4000-8000-000000000004");
  private static final String PRIMEIRO = "00000000-0000-4000-8000-000000000011";
  private static final String SEGUNDO = "00000000-0000-4000-8000-000000000012";
  private static final String LEGADO = "0123456789abcdef";
  private static PostgreSQLContainer banco;
  private static NoDePersistenciaDeTeste a;
  private static NoDePersistenciaDeTeste b;

  @BeforeAll
  static void iniciarBancoExclusivoQuandoAExecucaoForAutorizada() throws Exception {
    banco = new PostgreSQLContainer("postgres:18").withDatabaseName("duora_t3").withReuse(false);
    banco.start();
    String esquema = "t3_" + UUID.randomUUID().toString().replace("-", "");
    try (Connection admin =
            DriverManager.getConnection(
                banco.getJdbcUrl(), banco.getUsername(), banco.getPassword());
        var comando = admin.createStatement()) {
      comando.execute("create schema " + esquema);
    }
    a = new NoDePersistenciaDeTeste(banco, esquema);
    Flyway.configure()
        .dataSource(a.pool())
        .schemas(esquema)
        .defaultSchema(esquema)
        .locations("classpath:db/migration")
        .cleanDisabled(true)
        .load()
        .migrate();
    if (!new ClassPathResource("db/migration/V80__encontro.sql").exists()) {
      a.transacao()
          .executeWithoutResult(status -> {
            Connection conexao = DataSourceUtils.getConnection(a.pool());
            try {
              ScriptUtils.executeSqlScript(
                  conexao, new ClassPathResource("encontro/contratos/v80-previsto.sql"));
            } finally {
              DataSourceUtils.releaseConnection(conexao, a.pool());
            }
          });
      System.getLogger(RepositorioDeEncontrosJdbcTest.class.getName())
          .log(
              System.Logger.Level.INFO,
              "Contrato usa DDL de teste; não é evidência de migração V80 produtiva.");
    }
    b = new NoDePersistenciaDeTeste(banco, esquema);
  }

  @AfterAll
  static void encerrarSomenteOsRecursosProprios() {
    FechamentoDeRecursos.fechar(
        () -> {
          if (b != null) b.close();
        },
        () -> {
          if (a != null) a.close();
        },
        () -> {
          if (banco != null) banco.stop();
        });
  }

  @BeforeEach
  void prepararSomenteOEsquemaProprio() {
    a.jdbc()
        .sql("truncate conta, encontro, participante_encontro, sala_compartilhada cascade")
        .update();
    for (ContaId conta : List.of(ANA, BIA, CAIO)) {
      a.jdbc()
          .sql(
              """
              insert into conta (id, email, estado, data_nascimento, criada_em, ativada_em)
              values (:id, :email, 'ATIVA', :nascimento, :agora, :agora)
              """)
          .param("id", conta.valor())
          .param("email", conta.valor() + "@teste.duora.invalid")
          .param("nascimento", LocalDate.of(1990, 5, 10))
          .param("agora", utc(INICIO))
          .update();
    }
  }

  @Test
  void inserirEGravarComVersaoSqlZeroEJogoQuarenta() {
    a.transacao()
        .executeWithoutResult(status -> {
          a.legado().travarEstado();
          a.encontros()
              .inserir(PRIMEIRO, Origem.PUBLICO, Terraco.ID, Optional.empty(), retrato(40));
        });

    assertThat(versaoSql(b, PRIMEIRO)).isZero();
    assertThat(retratoSql(b, PRIMEIRO).jogo().versao()).isEqualTo(40);
    assertThat(
            b.jdbc()
                .sql("select origem from encontro where id = :id")
                .param("id", uuid(PRIMEIRO))
                .query(String.class)
                .single())
        .isEqualTo("PUBLICO");
  }

  @Test
  void salvarComVersaoCertaIncrementa() {
    inserirDireto(PRIMEIRO, 3, retrato(40), false);

    a.transacao()
        .executeWithoutResult(status -> {
          a.legado().travarEstado();
          a.encontros().salvar(PRIMEIRO, 3, retrato(99));
        });

    assertThat(versaoSql(b, PRIMEIRO)).isEqualTo(4);
    assertThat(retratoSql(b, PRIMEIRO).jogo().versao()).isEqualTo(99);
  }

  @Test
  void salvarComVersaoAntigaLancaConflito() {
    inserirDireto(PRIMEIRO, 7, retrato(40), false);

    assertThatThrownBy(() ->
            a.transacao()
                .executeWithoutResult(status -> {
                  a.legado().travarEstado();
                  a.encontros().salvar(PRIMEIRO, 6, retrato(99));
                }))
        .isInstanceOf(ConflitoDePersistencia.class);

    assertThat(versaoSql(b, PRIMEIRO)).isEqualTo(7);
    assertThat(retratoSql(b, PRIMEIRO).jogo().versao()).isEqualTo(40);
  }

  @Test
  void segundoEncontroAtivoDaMesmaContaFalha() {
    inserirDireto(PRIMEIRO, 0, retrato(40), false);
    inserirDireto(SEGUNDO, 0, criadorAguardando(), false);

    assertThatThrownBy(() ->
            b.transacao()
                .executeWithoutResult(status -> {
                  b.legado().travarEstado();
                  b.encontros().entrar(SEGUNDO, ANA, Assento.B);
                }))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoSala.JA_EM_ENCONTRO));

    assertThat(ativosDe(ANA)).isEqualTo(1);
    assertThat(
            a.jdbc()
                .sql(
                    "select encontro_id::text from participante_encontro where conta_id = :conta"
                        + " and ativo")
                .param("conta", ANA.valor())
                .query(String.class)
                .single())
        .isEqualTo(PRIMEIRO);
  }

  @Test
  void sairTodosLiberaParaOutroEncontro() {
    inserirDireto(PRIMEIRO, 0, retrato(40), false);
    inserirDireto(SEGUNDO, 0, criadorAguardando(), false);

    a.transacao()
        .executeWithoutResult(status -> {
          a.legado().travarEstado();
          a.encontros().sairTodos(PRIMEIRO);
          a.encontros().entrar(SEGUNDO, ANA, Assento.B);
        });

    assertThat(
            b.jdbc()
                .sql("select count(*) from participante_encontro where encontro_id = :id and ativo")
                .param("id", uuid(PRIMEIRO))
                .query(Integer.class)
                .single())
        .isZero();
    assertThat(
            b.jdbc()
                .sql("select count(*) from participante_encontro where encontro_id = :id")
                .param("id", uuid(PRIMEIRO))
                .query(Integer.class)
                .single())
        .isEqualTo(2);
    assertThat(ativosDe(ANA)).isEqualTo(1);
    assertThat(ativosDe(BIA)).isZero();
  }

  @Test
  void rollbackDesfazEstadoEVersaoSql() {
    inserirDireto(PRIMEIRO, 3, retrato(40), false);

    a.transacao()
        .executeWithoutResult(status -> {
          a.legado().travarEstado();
          a.encontros().salvar(PRIMEIRO, 3, retrato(99));
          assertThat(versaoSql(a, PRIMEIRO)).isEqualTo(4);
          assertThat(retratoSql(a, PRIMEIRO).jogo().versao()).isEqualTo(99);
          status.setRollbackOnly();
        });

    assertThat(versaoSql(b, PRIMEIRO)).isEqualTo(3);
    assertThat(retratoSql(b, PRIMEIRO).jogo().versao()).isEqualTo(40);
  }

  @Test
  void rollbackDesfazParticipacao() {
    inserirDireto(PRIMEIRO, 0, criadorAguardando(), false);

    a.transacao()
        .executeWithoutResult(status -> {
          a.legado().travarEstado();
          a.encontros().entrar(PRIMEIRO, ANA, Assento.B);
          assertThat(ativosDe(ANA)).isEqualTo(1);
          status.setRollbackOnly();
        });

    assertThat(ativosDe(ANA)).isZero();
  }

  @Test
  void abertosFiltraEncerradosEPreservaMetadadosEmOutroPool() {
    inserirDireto(PRIMEIRO, 7, retrato(40), false);
    inserirDireto(SEGUNDO, 9, retrato(99), true);

    List<EncontroGravado> abertos = b.encontros().abertos();

    assertThat(abertos).hasSize(1);
    EncontroGravado aberto = abertos.getFirst();
    assertThat(aberto.id()).isEqualTo(PRIMEIRO);
    assertThat(aberto.origem()).isEqualTo(Origem.PUBLICO);
    assertThat(aberto.cenarioId()).isEqualTo(Terraco.ID);
    assertThat(aberto.versao()).isEqualTo(7);
    assertThat(aberto.retrato().jogo().versao()).isEqualTo(40);
    assertThat(aberto.retrato().participantes().get(Assento.B).fotoEleita()).isEmpty();
    assertThat(aberto.abertoEm()).isEqualTo(INICIO);
    assertThat(aberto.encerradoEm()).isEmpty();
  }

  @Test
  void abertosPreservaConvitePrivadoETerminoEmOutroPool() {
    inserirDireto(PRIMEIRO, 0, retrato(40), false);
    String conviteResumo = "a".repeat(64);
    Instant terminaEm = INICIO.plusSeconds(1800);
    a.jdbc()
        .sql(
            """
            update encontro
            set origem = 'PRIVADO', convite_resumo = :resumo, termina_em = :termina
            where id = :id
            """)
        .param("resumo", conviteResumo)
        .param("termina", utc(terminaEm))
        .param("id", uuid(PRIMEIRO))
        .update();

    List<EncontroGravado> abertos = b.encontros().abertos();

    assertThat(abertos).hasSize(1);
    EncontroGravado encontro = abertos.getFirst();
    assertThat(encontro.origem()).isEqualTo(Origem.PRIVADO);
    assertThat(encontro.conviteResumo()).contains(conviteResumo);
    assertThat(encontro.abertoEm()).isEqualTo(INICIO);
    assertThat(encontro.terminaEm()).contains(terminaEm);
    assertThat(encontro.encerradoEm()).isEmpty();
    assertThat(encontro.motivo()).isEmpty();
    assertThat(encontro.versao()).isZero();
    assertThat(encontro.retrato().jogo().versao()).isEqualTo(40);
  }

  @Test
  void abertosRecusaCenarioDaLinhaQueNaoEstaNoCatalogo() {
    inserirDireto(PRIMEIRO, 7, retrato(40), false);
    a.jdbc()
        .sql("update encontro set cenario_id = 'cenario-inexistente' where id = :id")
        .param("id", uuid(PRIMEIRO))
        .update();
    String antes = xmin(PRIMEIRO);

    assertThatThrownBy(() -> b.encontros().abertos())
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Retrato de encontro inválido.");

    assertThat(xmin(PRIMEIRO)).isEqualTo(antes);
    assertThat(versaoSql(a, PRIMEIRO)).isEqualTo(7);
  }

  @Test
  void abertosEmOutroPoolNaoGravaNemTrocaOContadorSql() {
    inserirDireto(PRIMEIRO, 7, retrato(40), false);
    String antes = xmin(PRIMEIRO);

    for (int i = 0; i < 5; i++) {
      assertThat(b.encontros().abertos()).hasSize(1);
    }

    assertThat(xmin(PRIMEIRO)).isEqualTo(antes);
    assertThat(versaoSql(a, PRIMEIRO)).isEqualTo(7);
    assertThat(retratoSql(a, PRIMEIRO).jogo().versao()).isEqualTo(40);
  }

  @Test
  void duasConexoesComMesmaVersaoLidaTemUmUnicoVencedor() throws Exception {
    inserirDireto(PRIMEIRO, 3, retrato(40), false);
    CountDownLatch travado = new CountDownLatch(1);
    CountDownLatch liberar = new CountDownLatch(1);
    AtomicInteger pidB = new AtomicInteger();

    try (var tarefas = Executors.newFixedThreadPool(2)) {
      var primeiro =
          tarefas.submit(() ->
              a.transacao()
                  .executeWithoutResult(status -> {
                    limitarEspera(a);
                    a.legado().travarEstado();
                    travado.countDown();
                    esperar(liberar);
                    a.encontros().salvar(PRIMEIRO, 3, retrato(99));
                  }));
      try {
        esperar(travado);
        var segundo =
            tarefas.submit(() -> {
              try {
                b.transacao()
                    .executeWithoutResult(status -> {
                      limitarEspera(b);
                      pidB.set(
                          b.jdbc().sql("select pg_backend_pid()").query(Integer.class).single());
                      b.legado().travarEstado();
                      b.encontros().salvar(PRIMEIRO, 3, retrato(100));
                    });
                return "SALVOU";
              } catch (ConflitoDePersistencia esperado) {
                return "CONFLITO";
              }
            });
        await()
            .atMost(Duration.ofSeconds(5))
            .until(() ->
                pidB.get() != 0
                    && a.jdbc()
                        .sql(
                            "select wait_event_type = 'Lock' from pg_stat_activity where pid ="
                                + " :pid")
                        .param("pid", pidB.get())
                        .query(Boolean.class)
                        .optional()
                        .orElse(false));
        liberar.countDown();
        primeiro.get(10, TimeUnit.SECONDS);
        assertThat(segundo.get(10, TimeUnit.SECONDS)).isEqualTo("CONFLITO");
      } finally {
        liberar.countDown();
      }
    }

    assertThat(versaoSql(a, PRIMEIRO)).isEqualTo(4);
    assertThat(retratoSql(b, PRIMEIRO).jogo().versao()).isEqualTo(99);
  }

  @Test
  void idLegado16HexNaoViraAliasDeUuid() throws Exception {
    RepositorioDeSalas.Registro antes = inserirLegado();

    assertThatThrownBy(() ->
            a.transacao()
                .executeWithoutResult(status -> {
                  a.legado().travarEstado();
                  a.encontros()
                      .inserir(LEGADO, Origem.PUBLICO, Terraco.ID, Optional.empty(), retrato(40));
                }))
        .isInstanceOf(IllegalArgumentException.class);

    assertThat(b.legado().porId(LEGADO)).contains(antes);
    assertThat(b.jdbc().sql("select count(*) from encontro").query(Integer.class).single())
        .isZero();
  }

  @Test
  void escritaNovaNaoRegravaSnapshotOuIndicesV1() throws Exception {
    RepositorioDeSalas.Registro antes = inserirLegado();
    String snapshot =
        a.jdbc()
            .sql("select snapshot::text from sala_compartilhada where id = :id")
            .param("id", LEGADO)
            .query(String.class)
            .single();

    a.transacao()
        .executeWithoutResult(status -> {
          a.legado().travarEstado();
          a.encontros()
              .inserir(PRIMEIRO, Origem.PUBLICO, Terraco.ID, Optional.empty(), retrato(40));
        });

    assertThat(b.legado().porId(LEGADO)).contains(antes);
    assertThat(
            b.jdbc()
                .sql("select snapshot::text from sala_compartilhada where id = :id")
                .param("id", LEGADO)
                .query(String.class)
                .single())
        .isEqualTo(snapshot);
    assertThat(
            b.jdbc()
                .sql("select count(*) from sala_assento where sala_id = :id")
                .param("id", LEGADO)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void existeEncontroAtivoOuRecenteRespeitaAtivoLimiteEMesmaConta() {
    inserirDireto(PRIMEIRO, 0, retrato(0), false);
    assertThat(a.encontros().existeEncontroAtivoOuRecente(ANA, BIA, INICIO.plusSeconds(999)))
        .isTrue();
    assertThat(a.encontros().existeEncontroAtivoOuRecente(ANA, ANA, INICIO)).isFalse();
    assertThat(a.encontros().existeEncontroAtivoOuRecente(ANA, CAIO, INICIO)).isFalse();

    inserirDireto(
        SEGUNDO,
        0,
        new RetratoGravado(
            "ENCERRADO",
            Estado.inicial(),
            Map.of(
                Assento.A,
                new ParticipanteGravado(Assento.A, ANA, "Ana", Optional.empty()),
                Assento.B,
                new ParticipanteGravado(Assento.B, CAIO, "Caio", Optional.empty())),
            Optional.empty(),
            Set.of()),
        true);
    Instant encerradoEm = INICIO.plusSeconds(60);
    assertThat(a.encontros().existeEncontroAtivoOuRecente(ANA, CAIO, encerradoEm)).isTrue();
    assertThat(a.encontros().existeEncontroAtivoOuRecente(CAIO, ANA, encerradoEm.minusSeconds(1)))
        .isTrue();
    assertThat(a.encontros().existeEncontroAtivoOuRecente(ANA, CAIO, encerradoEm.plusSeconds(1)))
        .isFalse();
  }

  private static void inserirDireto(
      String id, long versaoSql, RetratoGravado retrato, boolean encerrado) {
    // Fixtures independentes da operação sob teste: uma falha em inserir não mascara salvar/ler.
    a.jdbc()
        .sql(
            """
            insert into encontro (id, origem, cenario_id, versao, estado, aberto_em, encerrado_em, motivo)
            values (:id, 'PUBLICO', 'terraco', :versao, cast(:estado as jsonb), :aberto, :encerrado, :motivo)
            """)
        .param("id", uuid(id))
        .param("versao", versaoSql)
        .param("estado", a.codec().escrever(retrato))
        .param("aberto", utc(INICIO))
        .param("encerrado", encerrado ? utc(INICIO.plusSeconds(60)) : null)
        .param("motivo", encerrado ? "SAIU" : null)
        .update();
    retrato
        .participantes()
        .values()
        .forEach(pessoa -> participarDireto(id, pessoa.conta(), pessoa.assento(), !encerrado));
  }

  private static void participarDireto(String id, ContaId conta, Assento assento, boolean ativo) {
    a.jdbc()
        .sql(
            "insert into participante_encontro (encontro_id, conta_id, assento, ativo) values (:id,"
                + " :conta, :assento, :ativo)")
        .param("id", uuid(id))
        .param("conta", conta.valor())
        .param("assento", assento.name())
        .param("ativo", ativo)
        .update();
  }

  private static RepositorioDeSalas.Registro inserirLegado() throws Exception {
    String convite = "convite-legado-de-teste";
    String token = hash("assento-legado-de-teste");
    var pessoa = new RepositorioDeSalas.Pessoa(Assento.A, "Ana", token, null);
    var conteudo =
        new RepositorioDeSalas.Conteudo(
            Estado.inicial(), Map.of(Assento.A, pessoa), null, Set.of(), Map.of(Assento.A, INICIO));
    var registro =
        new RepositorioDeSalas.Registro(
            LEGADO,
            "ANONIMA",
            "terraco",
            INICIO,
            INICIO,
            null,
            hash(convite),
            convite,
            null,
            null,
            conteudo,
            Map.of(Assento.A, token));
    a.transacao()
        .executeWithoutResult(status -> {
          a.legado().travarEstado();
          a.legado().gravar(registro);
        });
    assertThat(b.legado().porId(LEGADO)).contains(registro);
    return registro;
  }

  private static RetratoGravado retrato(long versaoDoJogo) {
    var jogo =
        new Estado(
            new Fase.Montando(),
            versaoDoJogo,
            new Composicao(Map.of(Terraco.TELESCOPIO, Terraco.C1)),
            Set.of(),
            Optional.empty());
    return new RetratoGravado(
        "EM_ANDAMENTO",
        jogo,
        Map.of(
            Assento.A,
            new ParticipanteGravado(
                Assento.A,
                ANA,
                "Ana",
                Optional.of(new FotoId(uuid("00000000-0000-4000-8000-000000000003")))),
            Assento.B,
            new ParticipanteGravado(Assento.B, BIA, "Bia", Optional.empty())),
        Optional.empty(),
        Set.of());
  }

  private static RetratoGravado criadorAguardando() {
    return new RetratoGravado(
        "AGUARDANDO_CONVIDADO",
        Estado.inicial(),
        Map.of(Assento.A, new ParticipanteGravado(Assento.A, CAIO, "Caio", Optional.empty())),
        Optional.empty(),
        Set.of());
  }

  private static long versaoSql(NoDePersistenciaDeTeste no, String id) {
    return no.jdbc()
        .sql("select versao from encontro where id = :id")
        .param("id", uuid(id))
        .query(Long.class)
        .single();
  }

  private static RetratoGravado retratoSql(NoDePersistenciaDeTeste no, String id) {
    return no.jdbc()
        .sql("select estado::text as estado, cenario_id from encontro where id = :id")
        .param("id", uuid(id))
        .query((linha, numero) ->
            no.codec().ler(linha.getString("estado"), linha.getString("cenario_id")))
        .single();
  }

  private static String xmin(String id) {
    return a.jdbc()
        .sql("select xmin::text from encontro where id = :id")
        .param("id", uuid(id))
        .query(String.class)
        .single();
  }

  private static int ativosDe(ContaId conta) {
    return a.jdbc()
        .sql("select count(*) from participante_encontro where conta_id = :conta and ativo")
        .param("conta", conta.valor())
        .query(Integer.class)
        .single();
  }

  private static void limitarEspera(NoDePersistenciaDeTeste no) {
    no.jdbc().sql("set local lock_timeout = '8s'").update();
  }

  private static UUID uuid(String id) {
    return UUID.fromString(id);
  }

  private static ContaId conta(String id) {
    return new ContaId(uuid(id));
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }

  private static String hash(String valor) throws Exception {
    return HexFormat.of()
        .formatHex(
            MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8)));
  }

  private static void esperar(CountDownLatch sinal) {
    try {
      if (!sinal.await(10, TimeUnit.SECONDS))
        throw new AssertionError("A conexão não alcançou a barreira combinada.");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError(e);
    }
  }
}
