package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EntregaEspia.class)
class ConvitesDeConexaoTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private JsonMapper json;
  @Autowired private DataSource dataSource;
  @Autowired private EncontrosPrivados privados;
  @Autowired private AberturaDeEncontro encontros;
  @Autowired private HistoricoDeCenarios historico;
  @Autowired private EntregaEspia espia;
  @Autowired private Fila fila;
  @Autowired private VetosDePar vetos;
  @Autowired private ConfigDoPareamento config;
  @Autowired private ConvitesDeConexao ponte;
  @Autowired private Conexoes conexoes;
  @Autowired private ExclusaoDeConta exclusao;

  @Test
  void ponteExigeTransacaoDoOrquestrador() {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    assertThatThrownBy(() -> ponte.criarNaTransacao(ana.id(), Terraco.ID))
        .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    assertThatThrownBy(
            () -> ponte.aceitarPorIdNaTransacao(UUID.randomUUID().toString(), ana.id(), bia.id()))
        .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
  }

  @Test
  void falhaEntreEncontroEMensagemReverteTudo() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    UUID conexao = conectar(ana, pronta("Bia"));
    espia.esquecer();
    jdbc.sql(
            """
            create function e2_falhar_mensagem() returns trigger language plpgsql as $$
            begin raise exception 'e2 falha entre encontro e mensagem'; end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger e2_falhar_mensagem before insert on mensagem_conexao
            for each row when (new.tipo='CONVITE') execute function e2_falhar_mensagem()
            """)
        .update();
    try {
      convite(conexao, ana, "e2-rollback-0001").andExpect(status().isInternalServerError());
      long encontrosNovos = contar("encontro");
      long mensagensNovas = contar("mensagem_conexao");
      long cotasConfirmadas =
          jdbc.sql("select coalesce(sum(usados),0) from uso_conta_nova").query(Long.class).single();
      long outboxNova =
          jdbc.sql("select count(*) from evento_conta where nome='chat.conexao.mensagem'")
              .query(Long.class)
              .single();
      assertThat(encontrosNovos + mensagensNovas + cotasConfirmadas + outboxNova).isZero();
      assertThat(
              jdbc.sql("select count(*) from chave_de_idempotencia where chave='e2-rollback-0001'")
                  .query(Long.class)
                  .single())
          .isZero();
      assertThat(espia.acordadas()).isEmpty();
    } finally {
      jdbc.sql("drop trigger if exists e2_falhar_mensagem on mensagem_conexao").update();
      jdbc.sql("drop function if exists e2_falhar_mensagem()").update();
    }
    convite(conexao, ana, "e2-rollback-0001").andExpect(status().isCreated());
    convite(conexao, ana, "e2-rollback-0001").andExpect(status().isCreated());
    assertThat(contar("encontro")).isOne();
    assertThat(contar("mensagem_conexao")).isOne();
  }

  @Test
  void pontePreservaPrecondicoesECotasDaFachada() throws Exception {
    ContaDeTeste semPerfil = contas.criarVerificada();
    UUID semPerfilConexao = conectar(semPerfil, pronta("Bia"));
    convite(semPerfilConexao, semPerfil, "e2-perfil-0001")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("PERFIL_INCOMPLETO"));
    ContaDeTeste ana = pronta("Ana");
    UUID conexao = conectar(ana, pronta("Eva"));
    for (int i = 0; i < 3; i++) {
      JsonNode criado =
          ler(convite(conexao, ana, "e2-cota-000" + i).andExpect(status().isCreated()));
      encontros.cancelar(criado.get("encontroId").asString());
    }
    convite(conexao, ana, "e2-cota-0003")
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_CONTA_NOVA"));
    assertThat(contar("mensagem_conexao")).isEqualTo(3);
    assertThat(
            jdbc.sql("select usados from uso_conta_nova where conta_id=:conta and tipo='CONVITE'")
                .param("conta", ana.id().valor())
                .query(Integer.class)
                .single())
        .isEqualTo(3);
  }

  @Test
  void criadorOcupadoNaoCriaSegundoConvite() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    UUID conexao = conectar(ana, pronta("Bia"));
    convite(conexao, ana, "e2-ocupacao-0001").andExpect(status().isCreated());
    convite(conexao, ana, "e2-ocupacao-0002")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("JA_EM_ENCONTRO"));
    assertThat(contar("encontro")).isOne();
    assertThat(contar("mensagem_conexao")).isOne();
  }

  @Test
  void admissaoPgDoChatTambemAbrangeConvite() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    UUID conexao = conectar(ana, pronta("Bia"));
    for (int i = 0; i < 10; i++) {
      mvc.perform(
              post("/api/conexoes/{id}/mensagens", conexao)
                  .cookie(cookie(ana))
                  .header(MesmaOrigem.CABECALHO, "1")
                  .header("Idempotency-Key", "e2-texto-000" + i)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"texto\":\"oi\"}"))
          .andExpect(status().isCreated());
    }
    convite(conexao, ana, "e2-admissao-0001")
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_TAXA"));
    assertThat(contar("encontro")).isZero();
    assertThat(contar("uso_conta_nova")).isZero();
    assertThat(contar("mensagem_conexao")).isEqualTo(10);
  }

  @Test
  void duasAceitacoesProduzemUmIngresso() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    String encontro =
        ler(convite(conexao, ana, "e2-duas-0001").andExpect(status().isCreated()))
            .get("encontroId")
            .asString();
    jdbc.sql(
            """
            create function e2_pausar_aceite() returns trigger language plpgsql as $$
            begin
              if old.convite_resumo is not null and new.convite_resumo is null
                 and new.encerrado_em is null then perform pg_advisory_xact_lock(6008001); end if;
              return new;
            end $$
            """)
        .update();
    jdbc.sql(
            "create trigger e2_pausar_aceite before update on encontro for each row execute function e2_pausar_aceite()")
        .update();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor();
        Connection controle = dataSource.getConnection()) {
      controle.setAutoCommit(false);
      try (var statement = controle.createStatement()) {
        statement.execute("select pg_advisory_xact_lock(6008001)");
      }
      var primeira =
          executor.submit(() ->
              aceitar(conexao, encontro, bia, "e2-duas-aceite-0001")
                  .andReturn()
                  .getResponse()
                  .getStatus());
      await()
          .atMost(Duration.ofSeconds(10))
          .untilAsserted(() -> assertThat(pidsNoPortao()).hasSize(1));
      int pidPrimeira = pidsNoPortao().getFirst();
      var segunda =
          executor.submit(() ->
              aceitar(conexao, encontro, bia, "e2-duas-aceite-0002")
                  .andReturn()
                  .getResponse()
                  .getStatus());
      await()
          .atMost(Duration.ofSeconds(10))
          .untilAsserted(() ->
              assertThat(
                      jdbc.sql(
                              "select pid from pg_stat_activity where :primeira=any(pg_blocking_pids(pid))")
                          .param("primeira", pidPrimeira)
                          .query(Integer.class)
                          .list())
                  .isNotEmpty());
      assertThat(primeira.isDone()).isFalse();
      assertThat(segunda.isDone()).isFalse();
      controle.commit();
      assertThat(List.of(primeira.get(10, TimeUnit.SECONDS), segunda.get(10, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(200, 404);
      assertThat(
              jdbc.sql(
                      "select count(*) from participante_encontro where encontro_id=:id and assento='B'")
                  .param("id", UUID.fromString(encontro))
                  .query(Long.class)
                  .single())
          .isOne();
      assertThat(historico.jogados(ana.id())).containsExactly(Terraco.ID);
      assertThat(historico.jogados(bia.id())).containsExactly(Terraco.ID);
      assertThat(
              jdbc.sql("select versao from encontro where id=:id")
                  .param("id", UUID.fromString(encontro))
                  .query(Long.class)
                  .single())
          .isOne();
    } finally {
      jdbc.sql("drop trigger if exists e2_pausar_aceite on encontro").update();
      jdbc.sql("drop function if exists e2_pausar_aceite()").update();
    }
  }

  @Test
  void convidadoOcupadoPreservaConviteParaOutraTentativa() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    String encontro =
        ler(convite(conexao, ana, "e2-convidado-0001").andExpect(status().isCreated()))
            .get("encontroId")
            .asString();
    var outro = privados.criar(bia.id(), Optional.of(Terraco.ID), null);
    aceitar(conexao, encontro, bia, "e2-convidado-0002")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("JA_EM_ENCONTRO"));
    encontros.cancelar(outro.encontroId());
    aceitar(conexao, encontro, bia, "e2-convidado-0002").andExpect(status().isOk());
  }

  @Test
  void filaEPausaPreservamPoliticasDoPrivado() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    fila.entrar(ana.id(), Optional.empty());
    fila.entrar(bia.id(), Optional.empty());
    String encontro =
        ler(convite(conexao, ana, "e2-fila-0001").andExpect(status().isCreated()))
            .get("encontroId")
            .asString();
    assertThat(
            jdbc.sql("select count(*) from fila_espera where conta_id=:conta")
                .param("conta", ana.id().valor())
                .query(Long.class)
                .single())
        .isZero();
    for (ContaDeTeste conta : List.of(ana, bia)) {
      mvc.perform(
              post("/api/perfil/pausa").cookie(cookie(conta)).header(MesmaOrigem.CABECALHO, "1"))
          .andExpect(status().isNoContent());
    }
    aceitar(conexao, encontro, bia, "e2-fila-0002").andExpect(status().isOk());
    assertThat(contar("fila_espera")).isZero();
  }

  @Test
  void vetoConectadosPermiteMasVetoRealRecusa() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    vetos.vetar(ParDeContas.de(ana.id(), bia.id()), MotivoVeto.CONECTADOS);
    String encontro =
        ler(convite(conexao, ana, "e2-veto-0001").andExpect(status().isCreated()))
            .get("encontroId")
            .asString();
    aceitar(conexao, encontro, bia, "e2-veto-0002").andExpect(status().isOk());
    encontros.cancelar(encontro);
    encontro =
        ler(convite(conexao, ana, "e2-veto-0003").andExpect(status().isCreated()))
            .get("encontroId")
            .asString();
    vetos.vetar(ParDeContas.de(ana.id(), bia.id()), MotivoVeto.NAO);
    aceitar(conexao, encontro, bia, "e2-veto-0004")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));
  }

  @Test
  void capacidadeCheiaPreservaConviteEContrato503() throws Exception {
    for (int i = 0; i < config.maximoSimultaneos(); i++) {
      ContaDeTeste criador = pronta("Criador");
      var privado = privados.criar(criador.id(), Optional.of(Terraco.ID), null);
      privados.entrar(pronta("Convidado").id(), privado.convite(), null);
    }
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    String encontro =
        ler(convite(conexao, ana, "e2-capacidade-0001").andExpect(status().isCreated()))
            .get("encontroId")
            .asString();
    aceitar(conexao, encontro, bia, "e2-capacidade-0002")
        .andExpect(status().isServiceUnavailable())
        .andExpect(header().string("Retry-After", "60"))
        .andExpect(jsonPath("$.codigo").value("CAPACIDADE_CHEIA"));
    assertThat(
            jdbc.sql("select convite_resumo is not null from encontro where id=:id")
                .param("id", UUID.fromString(encontro))
                .query(Boolean.class)
                .single())
        .isTrue();
  }

  @Test
  void limiteDeVintePorHoraECompartilhadoComLegado() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    UUID conexao = conectar(ana, pronta("Bia"));
    jdbc.sql("update conta set ativada_em=ativada_em-interval '8 days' where id=:conta")
        .param("conta", ana.id().valor())
        .update();
    for (int i = 0; i < 19; i++) {
      encontros.cancelar(privados.criar(ana.id(), Optional.of(Terraco.ID), null).encontroId());
    }
    String encontro =
        ler(convite(conexao, ana, "e2-taxa-0001").andExpect(status().isCreated()))
            .get("encontroId")
            .asString();
    encontros.cancelar(encontro);
    convite(conexao, ana, "e2-taxa-0002")
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_TAXA"));
    assertThat(contar("mensagem_conexao")).isOne();
  }

  @Test
  void revogacaoConcorrenteImpedeConviteAposEsperarAsGuardas() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    criarPortao("conexao", "new.desfeita_em is not null", 6008002);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor();
        Connection controle = dataSource.getConnection()) {
      controle.setAutoCommit(false);
      try (var statement = controle.createStatement()) {
        statement.execute("select pg_advisory_xact_lock(6008002)");
      }
      var revogando = executor.submit(() -> conexoes.desfazer(conexao, bia.id()));
      await()
          .atMost(Duration.ofSeconds(10))
          .untilAsserted(() -> assertThat(pidsNoPortao(6008002)).hasSize(1));
      int pid = pidsNoPortao(6008002).getFirst();
      var criando =
          executor.submit(() ->
              convite(conexao, ana, "e2-revoga-concorrente").andReturn().getResponse().getStatus());
      esperarBloqueadoPor(pid);
      controle.commit();
      assertThat(revogando.get(10, TimeUnit.SECONDS)).isTrue();
      assertThat(criando.get(10, TimeUnit.SECONDS)).isEqualTo(404);
      assertThat(contar("mensagem_conexao") + contar("encontro") + contar("uso_conta_nova"))
          .isZero();
    } finally {
      removerPortao("conexao");
    }
  }

  @Test
  void exclusaoConcorrenteNaoRecriaIngressoNemHistorico() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    String encontro =
        ler(convite(conexao, ana, "e2-exclusao-criar").andExpect(status().isCreated()))
            .get("encontroId")
            .asString();
    criarPortao("conta", "new.estado='EXCLUIDA'", 6008003);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor();
        Connection controle = dataSource.getConnection()) {
      controle.setAutoCommit(false);
      try (var statement = controle.createStatement()) {
        statement.execute("select pg_advisory_xact_lock(6008003)");
      }
      var excluindo = executor.submit(() -> exclusao.excluir(ana.id(), true));
      await()
          .atMost(Duration.ofSeconds(10))
          .untilAsserted(() -> assertThat(pidsNoPortao(6008003)).hasSize(1));
      int pid = pidsNoPortao(6008003).getFirst();
      var aceitando =
          executor.submit(() ->
              aceitar(conexao, encontro, bia, "e2-exclusao-aceitar")
                  .andReturn()
                  .getResponse()
                  .getStatus());
      esperarBloqueadoPor(pid);
      controle.commit();
      excluindo.get(10, TimeUnit.SECONDS);
      assertThat(aceitando.get(10, TimeUnit.SECONDS)).isEqualTo(404);
      assertThat(historico.jogados(ana.id())).isEmpty();
      assertThat(historico.jogados(bia.id())).isEmpty();
      assertThat(
              jdbc.sql("select count(*) from participante_encontro where ativo")
                  .query(Long.class)
                  .single())
          .isZero();
      assertThat(contar("mensagem_conexao")).isZero();
    } finally {
      removerPortao("conta");
    }
  }

  private void criarPortao(String tabela, String condicao, int chave) {
    jdbc.sql(
            "create function e2_portao_guarda() returns trigger language plpgsql as $$ begin perform pg_advisory_xact_lock("
                + chave
                + "); return new; end $$")
        .update();
    jdbc.sql(
            "create trigger e2_portao_guarda before update on "
                + tabela
                + " for each row when ("
                + condicao
                + ") execute function e2_portao_guarda()")
        .update();
  }

  private void removerPortao(String tabela) {
    jdbc.sql("drop trigger if exists e2_portao_guarda on " + tabela).update();
    jdbc.sql("drop function if exists e2_portao_guarda()").update();
  }

  private void esperarBloqueadoPor(int pid) {
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() ->
            assertThat(
                    jdbc.sql(
                            "select pid from pg_stat_activity where :bloqueador=any(pg_blocking_pids(pid))")
                        .param("bloqueador", pid)
                        .query(Integer.class)
                        .list())
                .isNotEmpty());
  }

  private List<Integer> pidsNoPortao() {
    return pidsNoPortao(6008001);
  }

  private List<Integer> pidsNoPortao(int chave) {
    return jdbc.sql(
            "select pid from pg_locks where locktype='advisory' and objid=:chave and not granted")
        .param("chave", chave)
        .query(Integer.class)
        .list();
  }

  private ContaDeTeste pronta(String nome) {
    return contas.criar(nome, LocalDate.of(1990, 5, 10));
  }

  private UUID conectar(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    var par = ParDeContas.de(a.id(), b.id());
    jdbc.sql("insert into conexao(id,conta_menor,conta_maior,criada_em) values(:id,:a,:b,:agora)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
    return id;
  }

  private ResultActions convite(UUID conexao, ContaDeTeste conta, String chave) throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/convites", conexao)
            .cookie(cookie(conta))
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", chave)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("cenario", Terraco.ID))));
  }

  private ResultActions aceitar(UUID conexao, String encontro, ContaDeTeste conta, String chave)
      throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/convites/{encontro}/aceitar", conexao, encontro)
            .cookie(cookie(conta))
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", chave));
  }

  private long contar(String tabela) {
    return jdbc.sql("select count(*) from " + tabela).query(Long.class).single();
  }

  private JsonNode ler(ResultActions resultado) throws Exception {
    return json.readTree(resultado.andReturn().getResponse().getContentAsString());
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", conta.cookie().substring("duora_sessao=".length()));
  }
}
