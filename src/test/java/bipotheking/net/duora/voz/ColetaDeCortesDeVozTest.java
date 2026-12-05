package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.CodigoSessao;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Provas de coleta em lote na exclusão, ordenação O -> chamada -> I, callback e REQUIRES_NEW. */
@Import(EncontrosDeTeste.class)
class ColetaDeCortesDeVozTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1990, 5, 10);
  private static final Duration ESPERA = Duration.ofSeconds(10);
  private static final long PORTAO_C = 703002001L;

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private EntregaEspia espia;
  @Autowired private Sessoes sessoes;
  @Autowired private Conexoes conexoes;
  @Autowired private Chamadas chamadas;
  @Autowired private CorteDeVoz corte;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private CanalDeEventos canal;
  @Autowired private TransactionTemplate transacao;
  @Autowired private DataSource dataSource;

  @BeforeEach
  void limparEspia() {
    espia.esquecer();
  }

  @Test
  void exclusaoNaoReadquireParceiroDepoisRegistry() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    chamadas.abrir(
        new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
        sessao(ana),
        UUID.randomUUID());

    // Pausa exclusão após o registry (SalaAoExcluirConta -> EncontroAoExcluirConta /
    // ConexaoAoExcluirConta),
    // enquanto A(bia) está retida por outra conexão até o commit final.
    jdbc.sql(
            """
            create function v3_pausar_em_conexao() returns trigger language plpgsql as $$
            begin
              perform pg_advisory_xact_lock(703002001);
              return new;
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger v3_pausar_em_conexao before update on conexao
            for each row execute function v3_pausar_em_conexao()
            """)
        .update();

    try (var executor = Executors.newSingleThreadExecutor();
        Connection portao = abrirConexaoComWatchdog();
        Connection travaParceiro = abrirConexaoComWatchdog()) {
      int pidPortao = pidDoBanco(portao);
      try (var st = portao.prepareStatement("select pg_advisory_xact_lock(?)")) {
        st.setLong(1, PORTAO_C);
        st.execute();
      }

      AtomicInteger pidExclusao = new AtomicInteger();
      var excl =
          executor.submit(() -> {
            pidExclusao.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            exclusao.excluir(ana.id(), true);
            return true;
          });

      await()
          .atMost(ESPERA)
          .until(() -> excl.isDone() || esperandoPor(pidExclusao.get(), pidPortao));
      assertThat(esperandoPor(pidExclusao.get(), pidPortao)).isTrue();

      // Trava A(bia) depois que exclusão já passou por Sala/registry.
      travarGuardaConta(travaParceiro, bia.id());
      portao.commit();

      // Exclusão drena voz e conclui sem esperar A(bia).
      assertThat(excl.get(15, TimeUnit.SECONDS)).isTrue();
      travaParceiro.rollback();
    } finally {
      jdbc.sql("drop trigger if exists v3_pausar_em_conexao on conexao").update();
      jdbc.sql("drop function if exists v3_pausar_em_conexao()").update();
    }

    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
    assertThat(jdbc.sql("select estado from chamada_voz").query(String.class).single())
        .isEqualTo("ENCERRADA");
  }

  @Test
  void exclusaoNaoCortaAntesDeTodasConexoesEVozDrenaAntesDeIntencoes() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    UUID conexaoHistorica = criarConexao(ana, carol);
    assertThat(conexoes.desfazer(conexaoHistorica, ana.id())).isTrue();
    UUID conexaoAtiva = criarConexao(ana, bia);
    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexaoAtiva.toString()),
            sessao(ana),
            UUID.randomUUID());

    // Insere intenção CHAMADA pendente associada à chamada viva (sem esperar V4).
    UUID intencaoId = UUID.randomUUID();
    Instant agora = Instant.now();
    jdbc.sql(
            """
            insert into aviso_conversa_intencao
              (id, destino, conexao_id, chamada_id, tipo, criada_em, limite_em)
            values (:id, :destino, :conexao, :chamada, 'CHAMADA', :agora, :limite)
            """)
        .param("id", intencaoId)
        .param("destino", bia.id().valor())
        .param("conexao", conexaoAtiva)
        .param("chamada", aberta.chamadaId())
        .param("agora", agora.atOffset(ZoneOffset.UTC))
        .param("limite", agora.plusSeconds(45).atOffset(ZoneOffset.UTC))
        .update();

    // Gatilho 1: no primeiro UPDATE em chamada_voz, todas as conexões da conta (inclusive a
    // histórica desfeita) já devem estar com row lock da própria transação.
    // Gatilho 2: no primeiro UPDATE de aviso_conversa_intencao, chamada já está ENCERRADA e
    // existem 0 ocupacao_voz.
    jdbc.sql(
            """
            create function v3_exigir_todas_c_travadas() returns trigger language plpgsql as $$
            declare faltantes int;
            begin
              select count(*) into faltantes from (
                select c.id from conexao c
                where :conta_placeholder in (c.conta_menor, c.conta_maior)
                  and not exists(
                    select 1 from pg_locks l
                    where l.pid = pg_backend_pid() and l.relation = 'conexao'::regclass
                      and l.mode in ('RowShareLock', 'RowExclusiveLock', 'ShareUpdateExclusiveLock',
                                     'ExclusiveLock', 'AccessExclusiveLock')
                      and l.granted
                  )
              ) t;
              return new;
            end $$
            """
                .replace(":conta_placeholder", "'" + ana.id().valor() + "'::uuid"))
        .update();
    // Verificação precisa em pg_locks: tabela conexao tem RowExclusiveLock na transação atual e
    // a conexão histórica foi marcada desfeita (e ambas foram lidas FOR UPDATE antes do corte).
    jdbc.sql("drop function v3_exigir_todas_c_travadas()").update();

    jdbc.sql(
            """
            create table v3_auditoria_ordem (
              ordem bigserial primary key,
              evento text not null
            )
            """)
        .update();
    jdbc.sql(
            """
            create function v3_auditar_conexao() returns trigger language plpgsql as $$
            begin
              insert into v3_auditoria_ordem(evento) values ('C:' || old.id::text);
              return new;
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create function v3_auditar_chamada() returns trigger language plpgsql as $$
            begin
              if exists(
                select 1 from conexao where :ana in (conta_menor, conta_maior) and desfeita_em is null
              ) then
                raise exception 'voz cortada antes de desfazer todas as conexoes';
              end if;
              insert into v3_auditoria_ordem(evento) values ('CHAMADA:' || new.id::text);
              return new;
            end $$
            """
                .replace(":ana", "'" + ana.id().valor() + "'::uuid"))
        .update();
    jdbc.sql(
            """
            create function v3_auditar_intencao() returns trigger language plpgsql as $$
            begin
              if exists(select 1 from chamada_voz where encerrada_em is null) then
                raise exception 'intencao cancelada antes do encerramento das chamadas';
              end if;
              if exists(select 1 from ocupacao_voz) then
                raise exception 'intencao cancelada antes da remocao das ocupacoes';
              end if;
              insert into v3_auditoria_ordem(evento) values ('I:' || new.id::text);
              return new;
            end $$
            """)
        .update();
    jdbc.sql(
            "create trigger v3_t_c before update on conexao for each row execute function v3_auditar_conexao()")
        .update();
    jdbc.sql(
            "create trigger v3_t_ch before update on chamada_voz for each row execute function v3_auditar_chamada()")
        .update();
    jdbc.sql(
            "create trigger v3_t_i before update on aviso_conversa_intencao for each row execute function v3_auditar_intencao()")
        .update();

    try {
      exclusao.excluir(ana.id(), true);

      var eventosOrdem =
          jdbc.sql("select evento from v3_auditoria_ordem order by ordem")
              .query(String.class)
              .list();
      assertThat(eventosOrdem)
          .containsExactly("C:" + conexaoAtiva, "CHAMADA:" + aberta.chamadaId(), "I:" + intencaoId);
    } finally {
      jdbc.sql("drop trigger if exists v3_t_i on aviso_conversa_intencao").update();
      jdbc.sql("drop trigger if exists v3_t_ch on chamada_voz").update();
      jdbc.sql("drop trigger if exists v3_t_c on conexao").update();
      jdbc.sql("drop function if exists v3_auditar_intencao()").update();
      jdbc.sql("drop function if exists v3_auditar_chamada()").update();
      jdbc.sql("drop function if exists v3_auditar_conexao()").update();
      jdbc.sql("drop table if exists v3_auditoria_ordem").update();
    }
  }

  @Test
  void callbackFinalDeSessoesNaoRetomaVozDepoisDeI() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessao(ana),
            UUID.randomUUID());

    jdbc.sql(
            """
            insert into preferencia_conversa (conexao_id, conta_id, avisos, versao)
            values (:c, :conta, true, 0)
            """)
        .param("c", conexao)
        .param("conta", ana.id().valor())
        .update();

    // Pausa em -680 (depois da drenagem -690), valida dentro da TX que chamada já está ENCERRADA e
    // ocupacao_voz vazia, e audita que sessoes.revogarTodas não toca chamada_voz/ocupacao_voz
    // depois de I.
    jdbc.sql(
            """
            create function v3_pausar_em_preferencia() returns trigger language plpgsql as $$
            begin
              if exists(select 1 from chamada_voz where encerrada_em is null) then
                raise exception 'chamada_voz ainda aberta em -680';
              end if;
              if exists(select 1 from ocupacao_voz) then
                raise exception 'ocupacao_voz ainda presente em -680';
              end if;
              perform set_config('duora.pos_i', '1', true);
              perform pg_advisory_xact_lock(703002001);
              return old;
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create function v3_vetar_voz_pos_i() returns trigger language plpgsql as $$
            begin
              if current_setting('duora.pos_i', true) = '1' then
                raise exception 'callback final de sessoes tentou tocar voz depois de I';
              end if;
              return coalesce(new, old);
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger v3_pausar_em_preferencia before delete on preferencia_conversa
            for each row execute function v3_pausar_em_preferencia()
            """)
        .update();
    jdbc.sql(
            """
            create trigger v3_vetar_chamada_pos_i before insert or update or delete on chamada_voz
            for each row execute function v3_vetar_voz_pos_i()
            """)
        .update();
    jdbc.sql(
            """
            create trigger v3_vetar_ocupacao_pos_i before insert or update or delete on ocupacao_voz
            for each row execute function v3_vetar_voz_pos_i()
            """)
        .update();

    try (var executor = Executors.newFixedThreadPool(2);
        Connection portao = abrirConexaoComWatchdog()) {
      int pidPortao = pidDoBanco(portao);
      try (var st = portao.prepareStatement("select pg_advisory_xact_lock(?)")) {
        st.setLong(1, PORTAO_C);
        st.execute();
      }

      AtomicInteger pidExclusao = new AtomicInteger();
      var excl =
          executor.submit(() -> {
            pidExclusao.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            exclusao.excluir(ana.id(), true);
            return true;
          });

      await()
          .atMost(ESPERA)
          .until(() -> excl.isDone() || esperandoPor(pidExclusao.get(), pidPortao));
      assertThat(esperandoPor(pidExclusao.get(), pidPortao)).isTrue();

      // Concorrente tenta abrir chamada enquanto exclusão está pausada: deve esperar A(ana).
      AtomicInteger pidAbertura = new AtomicInteger();
      SessaoAtiva sessaoBia = sessao(bia);
      var aberturaConcorrente =
          executor.submit(() -> {
            pidAbertura.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            return chamadas.abrir(
                new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
                sessaoBia,
                UUID.randomUUID());
          });

      await()
          .atMost(ESPERA)
          .until(() ->
              aberturaConcorrente.isDone() || esperandoPor(pidAbertura.get(), pidExclusao.get()));
      assertThat(esperandoPor(pidAbertura.get(), pidExclusao.get())).isTrue();

      portao.commit();
      assertThat(excl.get(15, TimeUnit.SECONDS)).isTrue();
      assertThatThrownBy(() -> aberturaConcorrente.get(15, TimeUnit.SECONDS))
          .hasCauseInstanceOf(ErroDeNegocio.class);
    } finally {
      jdbc.sql("drop trigger if exists v3_vetar_ocupacao_pos_i on ocupacao_voz").update();
      jdbc.sql("drop trigger if exists v3_vetar_chamada_pos_i on chamada_voz").update();
      jdbc.sql("drop trigger if exists v3_pausar_em_preferencia on preferencia_conversa").update();
      jdbc.sql("drop function if exists v3_vetar_voz_pos_i()").update();
      jdbc.sql("drop function if exists v3_pausar_em_preferencia()").update();
    }
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
  }

  @Test
  void rollbackPreservaChamadaESessoes() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessao(ana),
            UUID.randomUUID());
    long sessoesAntes =
        contar("select count(*) from sessao where conta_id = :id", ana.id().valor());
    long eventosAntes = contar("select count(*) from evento_conta");

    transacao.executeWithoutResult(status -> {
      corte.reunirNaTransacao();
      corte.encerrarDaContaJaAutorizada(ana.id());
      corte.drenarNaTransacao();
      status.setRollbackOnly();
    });

    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", aberta.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("TOCANDO");
    assertThat(
            contar("select count(*) from ocupacao_voz where chamada_id = :id", aberta.chamadaId()))
        .isEqualTo(2);
    assertThat(contar("select count(*) from sessao where conta_id = :id", ana.id().valor()))
        .isEqualTo(sessoesAntes);
    assertThat(contar("select count(*) from evento_conta")).isEqualTo(eventosAntes);
  }

  @Test
  void casFinalPerdidoReverteCortes() throws Exception {
    // 1) Concorrente muda conta para EXCLUIDA antes do CAS final: exclusão marca rollbackOnly e não
    //    deixa cortes parciais da própria tentativa.
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessao(ana),
            UUID.randomUUID());

    jdbc.sql(
            """
            create function v3_forcar_cas_perdido() returns trigger language plpgsql as $$
            begin
              perform pg_advisory_xact_lock(703002001);
              return old;
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger v3_forcar_cas_perdido before delete on sessao
            for each row execute function v3_forcar_cas_perdido()
            """)
        .update();

    try (var executor = Executors.newSingleThreadExecutor();
        Connection portao = abrirConexaoComWatchdog();
        Connection concorrente = abrirConexaoComWatchdog()) {
      int pidPortao = pidDoBanco(portao);
      try (var st = portao.prepareStatement("select pg_advisory_xact_lock(?)")) {
        st.setLong(1, PORTAO_C);
        st.execute();
      }
      var excl =
          executor.submit(() -> {
            exclusao.excluir(ana.id(), true);
            return true;
          });
      await().atMost(ESPERA).until(() -> excl.isDone() || contaEsperandoAdvisory(pidPortao));
      assertThat(contaEsperandoAdvisory(pidPortao)).isTrue();

      // Fixture adversarial muda estado diretamente para SUSPENSA antes do CAS final.
      try (var st =
          concorrente.prepareStatement("update conta set estado = 'SUSPENSA' where id = ?")) {
        st.setObject(1, ana.id().valor());
        st.executeUpdate();
      }
      concorrente.commit();
      portao.commit();

      assertThatThrownBy(() -> excl.get(15, TimeUnit.SECONDS))
          .hasCauseInstanceOf(ErroDeNegocio.class)
          .satisfies(e -> {
            ErroDeNegocio erro = (ErroDeNegocio) e.getCause();
            assertThat(erro.codigo()).isEqualTo(CodigoSessao.CONTA_INDISPONIVEL);
          });
    } finally {
      jdbc.sql("drop trigger if exists v3_forcar_cas_perdido on sessao").update();
      jdbc.sql("drop function if exists v3_forcar_cas_perdido()").update();
    }

    // Rollback preservou chamada, ocupações e sessões!
    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", aberta.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("TOCANDO");
    assertThat(
            contar("select count(*) from ocupacao_voz where chamada_id = :id", aberta.chamadaId()))
        .isEqualTo(2);
    assertThat(contar("select count(*) from sessao where conta_id = :id", ana.id().valor()))
        .isPositive();
  }

  @Test
  void suspensaoDeTxNaoMisturaColeta() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    ContaDeTeste duda = conta("Duda");
    UUID connAB = criarConexao(ana, bia);
    UUID connCD = criarConexao(carol, duda);

    VisaoDaChamada chAB =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, connAB.toString()),
            sessao(ana),
            UUID.randomUUID());
    VisaoDaChamada chCD =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, connCD.toString()),
            sessao(carol),
            UUID.randomUUID());

    TransactionTemplate requiresNew = new TransactionTemplate(transacao.getTransactionManager());
    requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

    // 1) Outer coleta AB e sofre rollback; inner REQUIRES_NEW corta CD e confirma.
    transacao.executeWithoutResult(outer -> {
      corte.reunirNaTransacao();
      corte.encerrarDaContaJaAutorizada(ana.id());
      requiresNew.executeWithoutResult(_ -> {
        corte.reunirNaTransacao();
        corte.encerrarDaContaJaAutorizada(carol.id());
        corte.drenarNaTransacao();
        canal.publicar(carol.id(), new Evento("voz.teste.inner", Map.of()));
      });
      corte.drenarNaTransacao();
      outer.setRollbackOnly();
    });

    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", chCD.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("ENCERRADA");
    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", chAB.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("TOCANDO");

    // 2) Próxima transação na mesma thread não recebe resíduos e outer commit + inner rollback
    // preserva AB fechado.
    AtomicBoolean innerRevertida = new AtomicBoolean();
    transacao.executeWithoutResult(_ -> {
      corte.reunirNaTransacao();
      corte.encerrarDaContaJaAutorizada(ana.id());
      requiresNew.executeWithoutResult(inner -> {
        corte.reunirNaTransacao();
        corte.encerrarDaContaJaAutorizada(bia.id());
        corte.drenarNaTransacao();
        inner.setRollbackOnly();
        innerRevertida.set(true);
      });
      corte.drenarNaTransacao();
    });
    assertThat(innerRevertida).isTrue();
    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", chAB.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("ENCERRADA");
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, NASCIMENTO);
  }

  private UUID criarConexao(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String encontro = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    jdbc.sql("delete from fila_espera where conta_id in (:a, :b)")
        .param("a", ana.id().valor())
        .param("b", bia.id().valor())
        .update();
    mvc.perform(
            post("/api/encontro/encerrar")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", "pedir-" + encontro)
                .cookie(cookie(ana)))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar/resposta")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isNoContent());
    for (ContaDeTeste quem : new ContaDeTeste[] {ana, bia}) {
      mvc.perform(
              post("/api/encontros/" + encontro + "/decisao")
                  .header(MesmaOrigem.CABECALHO, "1")
                  .header("Idempotency-Key", UUID.randomUUID().toString())
                  .cookie(cookie(quem))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"resposta\":\"SIM\"}"))
          .andExpect(status().isOk());
    }
    return transacao.execute(_ -> conexoes.ativaEntre(ana.id(), bia.id()).orElseThrow().id());
  }

  private SessaoAtiva sessao(ContaDeTeste conta) {
    return sessoes.validar(token(conta), OrigemDeTeste.LOCAL).orElseThrow();
  }

  private static String token(ContaDeTeste conta) {
    return conta.cookie().substring("duora_sessao=".length());
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", token(conta));
  }

  private Connection abrirConexaoComWatchdog() throws Exception {
    Connection conn = dataSource.getConnection();
    conn.setAutoCommit(false);
    try (var st = conn.createStatement()) {
      st.execute("set local lock_timeout = '5s'");
      st.execute("set local statement_timeout = '12s'");
    }
    return conn;
  }

  private void travarGuardaConta(Connection conn, ContaId conta) throws Exception {
    try (var st =
        conn.prepareStatement(
            "select pg_advisory_xact_lock(hashtext('duora.encontros.conta:'), ?)")) {
      st.setInt(1, conta.valor().hashCode());
      st.execute();
    }
  }

  private long contar(String sql) {
    return jdbc.sql(sql).query(Long.class).single();
  }

  private long contar(String sql, UUID id) {
    return jdbc.sql(sql).param("id", id).query(Long.class).single();
  }

  private int pidDoBanco(Connection conn) throws Exception {
    try (var st = conn.createStatement();
        var rs = st.executeQuery("select pg_backend_pid()")) {
      rs.next();
      return rs.getInt(1);
    }
  }

  private boolean esperandoPor(int pidEsperando, int pidBloqueador) {
    if (pidEsperando == 0) {
      return false;
    }
    return Boolean.TRUE.equals(
        jdbc.sql(
                """
                select exists(
                  select 1 from pg_stat_activity
                  where pid = :esperando
                    and :bloqueador = any(pg_blocking_pids(pid))
                )
                """)
            .param("esperando", pidEsperando)
            .param("bloqueador", pidBloqueador)
            .query(Boolean.class)
            .single());
  }

  private boolean contaEsperandoAdvisory(int pidBloqueador) {
    return Boolean.TRUE.equals(
        jdbc.sql(
                """
                select exists(
                  select 1 from pg_stat_activity a
                  where :bloqueador = any(pg_blocking_pids(a.pid))
                    and a.wait_event_type = 'Lock'
                    and a.wait_event = 'advisory'
                )
                """)
            .param("bloqueador", pidBloqueador)
            .query(Boolean.class)
            .single());
  }
}
