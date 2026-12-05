package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ConfirmacaoDeEntrada;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.DocumentoLegal;
import bipotheking.net.duora.conta.DocumentosLegais;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.RepositorioDeLinks;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.Resumos;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.voz.dominio.AcaoDaChamada;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.CodigoWeb;
import bipotheking.net.duora.web.MesmaOrigem;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDate;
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
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** Provas de ordem de locks, autorização de contextos e revogação transacional da voz (V3). */
@Import(EncontrosDeTeste.class)
class RevogacaoDeVozTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1990, 5, 10);
  private static final Duration ESPERA = Duration.ofSeconds(10);
  private static final long PORTAO_A = 703001001L;
  private static final long PORTAO_B = 703001002L;

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private EntregaEspia espia;
  @Autowired private Sessoes sessoes;
  @Autowired private Conexoes conexoes;
  @Autowired private Chamadas chamadas;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private ConfirmacaoDeEntrada confirmacao;
  @Autowired private RepositorioDeLinks links;
  @Autowired private DocumentosLegais documentos;
  @Autowired private TransactionTemplate transacao;
  @Autowired private DataSource dataSource;

  @BeforeEach
  void limparEspia() {
    espia.esquecer();
  }

  @Test
  void sessaoConferidaAntesDeOcupacao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    SessaoAtiva sessaoAna = sessao(ana);
    UUID clienteAna = UUID.randomUUID();
    String tokenAna = token(ana);

    try (var executor = Executors.newSingleThreadExecutor();
        Connection travaSessao = abrirConexaoComWatchdog()) {
      int pidTrava = pidDoBanco(travaSessao);
      try (var st = travaSessao.prepareStatement("select id from sessao where id = ? for update")) {
        st.setObject(1, sessaoAna.id());
        st.executeQuery().close();
      }

      AtomicInteger pidMutacao = new AtomicInteger();
      var abertura =
          executor.submit(() -> {
            pidMutacao.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            return chamadas.abrir(
                new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
                sessaoAna,
                clienteAna);
          });

      await()
          .atMost(ESPERA)
          .until(() -> abertura.isDone() || esperandoPor(pidMutacao.get(), pidTrava));
      assertThat(esperandoPor(pidMutacao.get(), pidTrava))
          .as("mutação deve aguardar a sessão antes de criar chamada/ocupação")
          .isTrue();
      assertThat(contar("select count(*) from chamada_voz")).isZero();
      assertThat(contar("select count(*) from ocupacao_voz")).isZero();

      try (var st = travaSessao.prepareStatement("delete from sessao where id = ?")) {
        st.setObject(1, sessaoAna.id());
        st.executeUpdate();
      }
      travaSessao.commit();

      assertThatThrownBy(() -> abertura.get(15, TimeUnit.SECONDS))
          .hasCauseInstanceOf(ErroDeNegocio.class)
          .satisfies(e -> {
            ErroDeNegocio erro = (ErroDeNegocio) e.getCause();
            assertThat(erro.codigo()).isEqualTo(CodigoWeb.NAO_AUTENTICADO);
          });
    }
    assertThat(sessoes.validar(tokenAna, OrigemDeTeste.LOCAL)).isEmpty();
    assertThat(contar("select count(*) from chamada_voz")).isZero();
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
    assertThat(contar("select count(*) from voz_consumo_taxa")).isZero();
  }

  @Test
  void logoutNaoAdquireContextoOuParceiro() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    SessaoAtiva sessaoAna = sessao(ana);
    UUID clienteAna = UUID.randomUUID();
    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()), sessaoAna, clienteAna);

    try (Connection travaParceiro = abrirConexaoComWatchdog();
        Connection travaRegistry = abrirConexaoComWatchdog()) {
      travarGuardaConta(travaParceiro, bia.id());
      travarRegistry(travaRegistry);

      sessoes.sair(ana.id(), token(ana));

      travaParceiro.rollback();
      travaRegistry.rollback();
    }

    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", aberta.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("ENCERRADA");
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
    assertThat(chamadas.atual(sessao(bia), UUID.randomUUID())).isEmpty();
    assertThat(chamadas.porId(aberta.chamadaId(), sessao(bia), UUID.randomUUID()))
        .hasValueSatisfying(v -> assertThat(v.estado()).isEqualTo(EstadoDaChamada.ENCERRADA));
    assertThatThrownBy(() ->
            chamadas.autorizarSinal(
                aberta.chamadaId(), sessao(bia), UUID.randomUUID(), aberta.negociacao()))
        .isInstanceOf(ErroDeNegocio.class);
  }

  @Test
  void exclusaoContraLogoutNaoInverteSessaoEVoz() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    SessaoAtiva sessaoAna = sessao(ana);
    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessaoAna,
            UUID.randomUUID());

    // Pausa exclusão depois da drenagem de voz (-690 -> -680 apaga preferencias/avisos) e
    // comprova dentro da própria TX que chamada_voz já está ENCERRADA e ocupacao_voz vazia.
    jdbc.sql(
            """
            create function v3_pausar_pos_drenagem() returns trigger language plpgsql as $$
            begin
              if exists(select 1 from chamada_voz where encerrada_em is null) then
                raise exception 'chamada_voz ainda aberta em -680';
              end if;
              if exists(select 1 from ocupacao_voz) then
                raise exception 'ocupacao_voz ainda presente em -680';
              end if;
              perform pg_advisory_xact_lock(703001001);
              return old;
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger v3_pausar_pos_drenagem before delete on preferencia_conversa
            for each row execute function v3_pausar_pos_drenagem()
            """)
        .update();
    jdbc.sql(
            """
            insert into preferencia_conversa (conexao_id, conta_id, avisos, versao)
            values (:c, :conta, true, 0)
            """)
        .param("c", conexao)
        .param("conta", ana.id().valor())
        .update();

    try (var executor = Executors.newFixedThreadPool(2);
        Connection portao = abrirConexaoComWatchdog()) {
      int pidPortao = pidDoBanco(portao);
      try (var st = portao.prepareStatement("select pg_advisory_xact_lock(?)")) {
        st.setLong(1, PORTAO_A);
        st.execute();
      }

      AtomicInteger pidExclusao = new AtomicInteger();
      var excl =
          executor.submit(() -> {
            transacao.executeWithoutResult(_ -> {
              pidExclusao.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
              jdbc.sql("set local statement_timeout = '15s'").update();
              exclusao.excluir(ana.id(), true);
            });
            return true;
          });

      await()
          .atMost(ESPERA)
          .until(() -> excl.isDone() || esperandoPor(pidExclusao.get(), pidPortao));
      assertThat(esperandoPor(pidExclusao.get(), pidPortao)).isTrue();
      // Enquanto exclusão está pausada após -690, S ainda está intacta na visão externa.

      AtomicInteger pidLogout = new AtomicInteger();
      var logout =
          executor.submit(() -> {
            pidLogout.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            sessoes.sair(ana.id(), token(ana));
            return true;
          });

      await()
          .atMost(ESPERA)
          .until(() -> logout.isDone() || esperandoPor(pidLogout.get(), pidExclusao.get()));
      assertThat(esperandoPor(pidLogout.get(), pidExclusao.get()))
          .as("logout espera A(ana) antes de travar S")
          .isTrue();
      // Logout ainda não travou S (outra conexão pode consultar sessao sem bloquear).
      assertThat(contar("select count(*) from sessao where id = :id", sessaoAna.id())).isOne();

      portao.commit();
      assertThat(excl.get(15, TimeUnit.SECONDS)).isTrue();
      assertThat(logout.get(15, TimeUnit.SECONDS)).isTrue();
    } finally {
      jdbc.sql("drop trigger if exists v3_pausar_pos_drenagem on preferencia_conversa").update();
      jdbc.sql("drop function if exists v3_pausar_pos_drenagem()").update();
    }

    assertThat(contar("select count(*) from sessao where conta_id = :id", ana.id().valor()))
        .isZero();
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
  }

  @Test
  void exclusaoContraMutacaoSessaoAntesDeVoz() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    SessaoAtiva sessaoAna = sessao(ana);
    UUID clienteAna = UUID.randomUUID();

    // Pausa mutação depois de A/C/S e antes de travar ocupacao_voz (no SELECT de cota ou insert
    // chamada).
    jdbc.sql(
            """
            create function v3_pausar_antes_de_chamada() returns trigger language plpgsql as $$
            begin
              perform pg_advisory_xact_lock(703001002);
              return new;
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger v3_pausar_antes_de_chamada before insert on chamada_voz
            for each row execute function v3_pausar_antes_de_chamada()
            """)
        .update();

    try (var executor = Executors.newFixedThreadPool(2);
        Connection portao = abrirConexaoComWatchdog()) {
      int pidPortao = pidDoBanco(portao);
      try (var st = portao.prepareStatement("select pg_advisory_xact_lock(?)")) {
        st.setLong(1, PORTAO_B);
        st.execute();
      }

      AtomicInteger pidMutacao = new AtomicInteger();
      var mutacao =
          executor.submit(() -> {
            pidMutacao.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            return chamadas.abrir(
                new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
                sessaoAna,
                clienteAna);
          });

      await()
          .atMost(ESPERA)
          .until(() -> mutacao.isDone() || esperandoPor(pidMutacao.get(), pidPortao));
      assertThat(esperandoPor(pidMutacao.get(), pidPortao)).isTrue();

      AtomicInteger pidExclusao = new AtomicInteger();
      var excl =
          executor.submit(() -> {
            pidExclusao.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            exclusao.excluir(ana.id(), true);
            return true;
          });

      await()
          .atMost(ESPERA)
          .until(() -> excl.isDone() || esperandoPor(pidExclusao.get(), pidMutacao.get()));
      assertThat(esperandoPor(pidExclusao.get(), pidMutacao.get()))
          .as("exclusão espera A(ana) detida pela mutação antes de tocar O")
          .isTrue();

      portao.commit();
      VisaoDaChamada aberta = mutacao.get(15, TimeUnit.SECONDS);
      assertThat(aberta.estado()).isEqualTo(EstadoDaChamada.TOCANDO);
      assertThat(excl.get(15, TimeUnit.SECONDS)).isTrue();
    } finally {
      jdbc.sql("drop trigger if exists v3_pausar_antes_de_chamada on chamada_voz").update();
      jdbc.sql("drop function if exists v3_pausar_antes_de_chamada()").update();
    }

    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
    assertThat(jdbc.sql("select estado from chamada_voz").query(String.class).single())
        .isEqualTo("ENCERRADA");
  }

  @Test
  void loginDuranteExclusaoNaoCriaInversao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste outra = conta("Outra");
    String emailAna =
        jdbc.sql("select email from conta where id = :id")
            .param("id", ana.id().valor())
            .query(String.class)
            .single();
    String tokenLink = "tok-login-exclusao-" + UUID.randomUUID();
    transacao.executeWithoutResult(_ ->
        links.gravar(
            UUID.randomUUID(),
            new Email(emailAna),
            Resumos.sha256(tokenLink),
            relogio.instant(),
            relogio.instant().plus(Duration.ofMinutes(15))));

    // Pausa confirmação após consumir link e antes de inserir nova sessão.
    jdbc.sql(
            """
            create function v3_pausar_antes_de_sessao() returns trigger language plpgsql as $$
            begin
              perform pg_advisory_xact_lock(703001001);
              return new;
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger v3_pausar_antes_de_sessao before insert on sessao
            for each row execute function v3_pausar_antes_de_sessao()
            """)
        .update();

    try (var executor = Executors.newFixedThreadPool(2);
        Connection portao = abrirConexaoComWatchdog();
        Connection travaA = abrirConexaoComWatchdog()) {
      int pidPortao = pidDoBanco(portao);
      try (var st = portao.prepareStatement("select pg_advisory_xact_lock(?)")) {
        st.setLong(1, PORTAO_A);
        st.execute();
      }

      AtomicInteger pidConfirmacao = new AtomicInteger();
      var conf =
          executor.submit(() -> {
            pidConfirmacao.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            return confirmacao.confirmar(tokenLink, OrigemDeTeste.LOCAL, Optional.of(token(outra)));
          });

      await()
          .atMost(ESPERA)
          .until(() -> conf.isDone() || esperandoPor(pidConfirmacao.get(), pidPortao));
      assertThat(esperandoPor(pidConfirmacao.get(), pidPortao)).isTrue();

      // Trava A(ana) em outra conexão: confirmação NÃO espera A(ana).
      travarGuardaConta(travaA, ana.id());
      portao.commit();

      var resultado = conf.get(15, TimeUnit.SECONDS);
      assertThat(resultado.tokenDaSessao()).isNotBlank();
      // A variante com tokenAnterior encerra a sessão antiga sem disparar hooks de A(outra).
      assertThat(sessoes.validar(token(outra), OrigemDeTeste.LOCAL)).isEmpty();
      travaA.rollback();

      // Exclusão seguinte alcança também a nova sessão aberta pela confirmação.
      exclusao.excluir(ana.id(), true);
      assertThat(sessoes.validar(resultado.tokenDaSessao(), OrigemDeTeste.LOCAL)).isEmpty();
    } finally {
      jdbc.sql("drop trigger if exists v3_pausar_antes_de_sessao on sessao").update();
      jdbc.sql("drop function if exists v3_pausar_antes_de_sessao()").update();
    }
  }

  @Test
  void recusaDeVerificacaoNaoAdquireATardiamente() throws Exception {
    ContaDeTeste menorSelfie = contas.criarAguardando("idade15", NASCIMENTO);
    String sessaoSelfie = iniciarSessaoDeVerificacao(menorSelfie, "SELFIE");

    try (var executor = Executors.newSingleThreadExecutor();
        Connection travaA = abrirConexaoComWatchdog();
        Connection observaConta = abrirConexaoComWatchdog()) {
      int pidTrava = pidDoBanco(travaA);
      travarGuardaConta(travaA, menorSelfie.id());

      AtomicInteger pidRota = new AtomicInteger();
      var recusaSelfie =
          executor.submit(() -> {
            pidRota.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            return mvc.perform(
                    post("/api/conta/verificacao/sessao/" + sessaoSelfie + "/resultado")
                        .header(MesmaOrigem.CABECALHO, "1")
                        .cookie(cookie(menorSelfie)))
                .andReturn()
                .getResponse()
                .getStatus();
          });

      await()
          .atMost(ESPERA)
          .until(() -> recusaSelfie.isDone() || esperandoPor(pidRota.get(), pidTrava));
      assertThat(esperandoPor(pidRota.get(), pidTrava))
          .as("RECUSADA por selfie deve esperar A antes de travar e-mail/conta/tentativa")
          .isTrue();

      // Segunda conexão consegue travar a linha da conta sem esperar a recusa.
      try (var st =
          observaConta.prepareStatement("select id from conta where id = ? for update nowait")) {
        st.setObject(1, menorSelfie.id().valor());
        st.executeQuery().close();
      }
      observaConta.rollback();

      travaA.commit();
      assertThat(recusaSelfie.get(15, TimeUnit.SECONDS)).isEqualTo(422);
    }

    // Fluxo de documento: DÚVIDA na selfie -> RECUSADA no documento também adquire A cedo.
    ContaDeTeste menorDoc = contas.criarAguardando("idade19+docmenor", NASCIMENTO);
    String sessaoDuvida = iniciarSessaoDeVerificacao(menorDoc, "SELFIE");
    mvc.perform(
            post("/api/conta/verificacao/sessao/" + sessaoDuvida + "/resultado")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(menorDoc)))
        .andExpect(status().isOk());
    String sessaoDoc = iniciarSessaoDeVerificacao(menorDoc, "DOCUMENTO");

    try (var executor = Executors.newSingleThreadExecutor();
        Connection travaA = abrirConexaoComWatchdog();
        Connection observaConta = abrirConexaoComWatchdog()) {
      int pidTrava = pidDoBanco(travaA);
      travarGuardaConta(travaA, menorDoc.id());

      var recusaDoc =
          executor.submit(() ->
              mvc.perform(
                      multipart("/api/conta/verificacao/documento")
                          .file(new MockMultipartFile("frente", "f.jpg", "image/jpeg", jpeg("f")))
                          .file(new MockMultipartFile("verso", "v.jpg", "image/jpeg", jpeg("v")))
                          .param("sessaoId", sessaoDoc)
                          .header(MesmaOrigem.CABECALHO, "1")
                          .cookie(cookie(menorDoc)))
                  .andReturn()
                  .getResponse()
                  .getStatus());

      await()
          .atMost(ESPERA)
          .until(() -> recusaDoc.isDone() || contaEsperandoGuarda(menorDoc.id(), pidTrava));
      assertThat(contaEsperandoGuarda(menorDoc.id(), pidTrava))
          .as("RECUSADA por documento deve esperar A antes da conta")
          .isTrue();
      try (var st =
          observaConta.prepareStatement("select id from conta where id = ? for update nowait")) {
        st.setObject(1, menorDoc.id().valor());
        st.executeQuery().close();
      }
      observaConta.rollback();

      travaA.commit();
      assertThat(recusaDoc.get(15, TimeUnit.SECONDS)).isEqualTo(422);
    }

    // APROVADA e REPETIR não adquirem A e continuam com seus efeitos normalmente.
    ContaDeTeste aprovada = contas.criarAguardando("aprovado", NASCIMENTO);
    String sessaoAprov = iniciarSessaoDeVerificacao(aprovada, "SELFIE");
    try (Connection travaA = abrirConexaoComWatchdog()) {
      travarGuardaConta(travaA, aprovada.id());
      mvc.perform(
              post("/api/conta/verificacao/sessao/" + sessaoAprov + "/resultado")
                  .header(MesmaOrigem.CABECALHO, "1")
                  .cookie(cookie(aprovada)))
          .andExpect(status().isOk());
      travaA.rollback();
    }
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", aprovada.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("ATIVA");
  }

  @Test
  void cadastroRecusadoPreparaAntesDoEmail() throws Exception {
    ContaDeTeste menor = contas.criar(EstadoConta.PENDENTE, null);
    String termos = documentos.atual(DocumentoLegal.TERMOS).versao();
    String priv = documentos.atual(DocumentoLegal.PRIVACIDADE).versao();
    LocalDate quinzeAnos = LocalDate.now(relogio).minusYears(15);

    try (var executor = Executors.newSingleThreadExecutor();
        Connection travaA = abrirConexaoComWatchdog();
        Connection observaConta = abrirConexaoComWatchdog()) {
      int pidTrava = pidDoBanco(travaA);
      travarGuardaConta(travaA, menor.id());

      var cadastroMenor =
          executor.submit(() ->
              mvc.perform(
                      post("/api/conta/cadastro")
                          .header(MesmaOrigem.CABECALHO, "1")
                          .cookie(cookie(menor))
                          .contentType(MediaType.APPLICATION_JSON)
                          .content(
                              "{\"dataDeNascimento\":\""
                                  + quinzeAnos
                                  + "\",\"versaoTermos\":\""
                                  + termos
                                  + "\",\"versaoPrivacidade\":\""
                                  + priv
                                  + "\",\"aceito\":true}"))
                  .andReturn()
                  .getResponse()
                  .getStatus());

      await()
          .atMost(ESPERA)
          .until(() -> cadastroMenor.isDone() || contaEsperandoGuarda(menor.id(), pidTrava));
      assertThat(contaEsperandoGuarda(menor.id(), pidTrava))
          .as("recusa por idade no cadastro deve esperar A antes de travar e-mail/conta")
          .isTrue();

      try (var st =
          observaConta.prepareStatement("select id from conta where id = ? for update nowait")) {
        st.setObject(1, menor.id().valor());
        st.executeQuery().close();
      }
      observaConta.rollback();

      travaA.commit();
      assertThat(cadastroMenor.get(15, TimeUnit.SECONDS)).isEqualTo(422);
    }
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", menor.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("EXCLUIDA");
  }

  @Test
  void rollbackDaRevogacaoMantemChamada() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    SessaoAtiva sessaoAna = sessao(ana);
    SessaoAtiva sessaoBia = sessao(bia);
    UUID clienteAna = UUID.randomUUID();
    UUID clienteBia = UUID.randomUUID();

    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()), sessaoAna, clienteAna);
    VisaoDaChamada ativa =
        chamadas.atualizar(
            aberta.chamadaId(), sessaoBia, clienteBia, aberta.negociacao(), AcaoDaChamada.ACEITAR);
    assertThat(ativa.estado()).isEqualTo(EstadoDaChamada.ATIVA);
    long eventosAntes = contar("select count(*) from evento_conta");

    transacao.executeWithoutResult(status -> {
      conexoes.desfazerNaTransacao(conexao, ana.id());
      status.setRollbackOnly();
    });

    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", aberta.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("ATIVA");
    assertThat(
            contar("select count(*) from ocupacao_voz where chamada_id = :id", aberta.chamadaId()))
        .isEqualTo(2);
    assertThat(contar("select count(*) from evento_conta")).isEqualTo(eventosAntes);
    chamadas.autorizarSinal(aberta.chamadaId(), sessaoAna, clienteAna, ativa.negociacao());
  }

  @Test
  void revogarELogoutEntreJvmsCortamChamadaESinal() throws Exception {
    try (var jvms = JvmsDeVoz.iniciar()) {
      var c = jvms.contas();

      // 1) logoutEmOutroNoCortaAmbos: chamada aberta/aceita no nó A; logout no nó B encerra chamada
      // e sinal.
      JsonNode sAna = jvms.a().executar("abrirSessao", Map.of("conta", c.ana().valor().toString()));
      JsonNode sBia = jvms.a().executar("abrirSessao", Map.of("conta", c.bia().valor().toString()));
      JsonNode connAB =
          jvms.a()
              .executar(
                  "criarConexao",
                  Map.of(
                      "contaA", c.ana().valor().toString(),
                      "contaB", c.bia().valor().toString()));
      UUID cliAna = UUID.randomUUID();
      UUID cliBia = UUID.randomUUID();

      JsonNode aberta =
          jvms.a()
              .executar(
                  "abrirChamadaFachada",
                  Map.of(
                      "token", sAna.get("token").asString(),
                      "contextoTipo", "CONEXAO",
                      "contextoId", connAB.get("conexaoId").asString(),
                      "clienteId", cliAna.toString()));
      JsonNode ativa =
          jvms.b()
              .executar(
                  "atualizarChamadaFachada",
                  Map.of(
                      "token", sBia.get("token").asString(),
                      "chamadaId", aberta.get("chamadaId").asString(),
                      "clienteId", cliBia.toString(),
                      "negociacao", aberta.get("negociacao").asLong(),
                      "acao", "ACEITAR"));
      assertThat(ativa.get("estado").asString()).isEqualTo("ATIVA");

      // Logout de Ana no nó B corta ocupações de ambos e impede sinal de Bia no nó A.
      jvms.b()
          .executar(
              "sair",
              Map.of("conta", c.ana().valor().toString(), "token", sAna.get("token").asString()));

      JsonNode atualBia =
          jvms.a()
              .executar(
                  "atualChamadaFachada",
                  Map.of("token", sBia.get("token").asString(), "clienteId", cliBia.toString()));
      assertThat(atualBia.get("presente").asBoolean()).isFalse();

      JsonNode sinalNegado =
          jvms.a()
              .executar(
                  "autorizarSinal",
                  Map.of(
                      "token", sBia.get("token").asString(),
                      "chamadaId", aberta.get("chamadaId").asString(),
                      "clienteId", cliBia.toString(),
                      "negociacao", ativa.get("negociacao").asLong()));
      assertThat(sinalNegado.get("erroCodigo").asString()).isEqualTo("CHAMADA_INEXISTENTE");

      // 2) revogarContraSinalNaoAutorizaAposCommit: nova chamada, nó B desfaz conexão -> nó A
      // recusa sinal.
      JsonNode sAna2 =
          jvms.a().executar("abrirSessao", Map.of("conta", c.ana().valor().toString()));
      JsonNode aberta2 =
          jvms.a()
              .executar(
                  "abrirChamadaFachada",
                  Map.of(
                      "token", sAna2.get("token").asString(),
                      "contextoTipo", "CONEXAO",
                      "contextoId", connAB.get("conexaoId").asString(),
                      "clienteId", cliAna.toString()));
      JsonNode ativa2 =
          jvms.a()
              .executar(
                  "atualizarChamadaFachada",
                  Map.of(
                      "token", sBia.get("token").asString(),
                      "chamadaId", aberta2.get("chamadaId").asString(),
                      "clienteId", cliBia.toString(),
                      "negociacao", aberta2.get("negociacao").asLong(),
                      "acao", "ACEITAR"));

      jvms.b()
          .executar(
              "desfazerConexao",
              Map.of(
                  "conexaoId", connAB.get("conexaoId").asString(),
                  "conta", c.bia().valor().toString()));

      JsonNode sinalAposRevogacao =
          jvms.a()
              .executar(
                  "autorizarSinal",
                  Map.of(
                      "token", sAna2.get("token").asString(),
                      "chamadaId", aberta2.get("chamadaId").asString(),
                      "clienteId", cliAna.toString(),
                      "negociacao", ativa2.get("negociacao").asLong()));
      assertThat(sinalAposRevogacao.get("erroCodigo").asString()).isEqualTo("CHAMADA_INEXISTENTE");
      assertThat(jvms.jdbc().sql("select count(*) from ocupacao_voz").query(Long.class).single())
          .isZero();
    }
  }

  private String iniciarSessaoDeVerificacao(ContaDeTeste conta, String finalidade)
      throws Exception {
    String resposta =
        mvc.perform(
                post("/api/conta/verificacao/sessao")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(conta))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"consentimentoBiometrico\":true,\"versaoConsentimento\":\""
                            + documentos.atual(DocumentoLegal.BIOMETRIA).versao()
                            + "\",\"finalidade\":\""
                            + finalidade
                            + "\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(resposta, "$.sessaoId");
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, NASCIMENTO);
  }

  private UUID criarConexao(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String encontro = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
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

  private static byte[] jpeg(String texto) {
    byte[] marcador = texto.getBytes(StandardCharsets.UTF_8);
    byte[] resultado = new byte[4 + marcador.length];
    resultado[0] = (byte) 0xFF;
    resultado[1] = (byte) 0xD8;
    resultado[2] = (byte) 0xFF;
    resultado[3] = (byte) 0xE0;
    System.arraycopy(marcador, 0, resultado, 4, marcador.length);
    return resultado;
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

  private void travarRegistry(Connection conn) throws Exception {
    try (var st =
        conn.prepareStatement(
            "select pg_advisory_xact_lock(hashtext('duora.salas.registry'), 0)")) {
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

  private boolean contaEsperandoGuarda(ContaId conta, int pidBloqueador) {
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
