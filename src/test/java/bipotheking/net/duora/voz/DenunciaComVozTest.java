package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.chat.ChatDoEncontro;
import bipotheking.net.duora.conexao.ChatDaConexao;
import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.conta.SuspensaoDeContas;
import bipotheking.net.duora.encontro.ConsultaDeEncontros;
import bipotheking.net.duora.encontro.SituacaoDoEncontro;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.moderacao.CodigoModeracao;
import bipotheking.net.duora.moderacao.ContextoDenuncia;
import bipotheking.net.duora.moderacao.Denuncias;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.NovaDenuncia;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.voz.dominio.AcaoDaChamada;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.CodigoWeb;
import bipotheking.net.duora.web.MesmaOrigem;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.sql.Connection;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;

/** Provas de corte transacional em denúncia, suspensão standalone, PARECE_MENOR e terceiros. */
@Import(EncontrosDeTeste.class)
class DenunciaComVozTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1990, 5, 10);
  private static final Duration ESPERA = Duration.ofSeconds(10);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private EntregaEspia espia;
  @Autowired private Sessoes sessoes;
  @Autowired private Conexoes conexoes;
  @Autowired private ChatDaConexao chatConexao;
  @Autowired private ChatDoEncontro chatEncontro;
  @Autowired private ConsultaDeEncontros encontros;
  @Autowired private SuspensaoDeContas suspensao;
  @Autowired private Denuncias denuncias;
  @Autowired private Chamadas chamadas;
  @Autowired private TransactionTemplate transacao;
  @Autowired private DataSource dataSource;

  @BeforeEach
  void limparEspia() {
    espia.esquecer();
  }

  @Test
  void suspensaoEPareceMenorNaoCortamAntesDaGuarda() throws Exception {
    // 1) Suspensão standalone bloqueada em A(ana) não encerra o encontro antes de A.
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroAB = entrarEncontro(ana, bia);
    chamadas.abrir(
        new ContextoDeVoz(TipoDeContexto.ENCONTRO, encontroAB), sessao(ana), UUID.randomUUID());

    try (var executor = Executors.newSingleThreadExecutor();
        Connection travaA = abrirConexaoComWatchdog()) {
      int pidTrava = pidDoBanco(travaA);
      travarGuardaConta(travaA, ana.id());

      AtomicInteger pidSusp = new AtomicInteger();
      var susp =
          executor.submit(() -> {
            pidSusp.set(jdbc.sql("select pg_backend_pid()").query(Integer.class).single());
            suspensao.suspender(ana.id(), "suspensao standalone");
            return true;
          });

      await().atMost(ESPERA).until(() -> susp.isDone() || esperandoPor(pidSusp.get(), pidTrava));
      assertThat(esperandoPor(pidSusp.get(), pidTrava))
          .as("suspensão standalone deve aguardar A antes de encerrar encontro/voz")
          .isTrue();
      assertThat(encontros.situacaoParaChat(bia.id()))
          .isInstanceOf(SituacaoDoEncontro.EmAndamento.class);
      assertThat(contar("select count(*) from ocupacao_voz")).isEqualTo(2);

      travaA.commit();
      assertThat(susp.get(15, TimeUnit.SECONDS)).isTrue();
    }
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
    assertThat(jdbc.sql("select estado from chamada_voz").query(String.class).single())
        .isEqualTo("ENCERRADA");

    // 2) Denúncia PARECE_MENOR de encontro anterior entre Ana2 e Bia2 enquanto Ana2 está em
    // encontro
    //    atual com terceiro Carol (com voz ativa!): corta voz do terceiro via drenagem final e U.
    ContaDeTeste ana2 = conta("Ana2");
    ContaDeTeste bia2 = conta("Bia2");
    ContaDeTeste carol = conta("Carol");
    String encontroAnterior = entrarEncontro(ana2, bia2);
    mvc.perform(
            post("/api/encontro/encerrar")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", "pedir-" + encontroAnterior)
                .cookie(cookie(ana2)))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar/resposta")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia2))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isNoContent());

    String encontroComTerceiro = entrarEncontro(ana2, carol);
    VisaoDaChamada chamadaComTerceiro =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.ENCONTRO, encontroComTerceiro),
            sessao(ana2),
            UUID.randomUUID());

    // Stream aberto de Ana2 sofre fencing via U antes/durante a drenagem final.
    mvc.perform(
            post("/api/denuncias")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia2))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"motivo\":\"PARECE_MENOR\",\"contexto\":{\"tipo\":\"ENCONTRO\",\"id\":\""
                        + encontroAnterior
                        + "\"}}"))
        .andExpect(status().isCreated());

    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", chamadaComTerceiro.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("ENCERRADA");
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", ana2.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("SUSPENSA");
    assertThat(chamadas.porId(chamadaComTerceiro.chamadaId(), sessao(carol), UUID.randomUUID()))
        .isEmpty();
    assertThatThrownBy(() ->
            chamadas.autorizarSinal(
                chamadaComTerceiro.chamadaId(),
                sessao(carol),
                UUID.randomUUID(),
                chamadaComTerceiro.negociacao()))
        .isInstanceOf(ErroDeNegocio.class);
  }

  @Test
  void denunciaSimplesCortaVozPreservaVinculo() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    var msg = chatConexao.enviar(conexao, sessao(bia), "oi antes da denuncia", null);

    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessao(ana),
            UUID.randomUUID());
    chamadas.atualizar(
        aberta.chamadaId(),
        sessao(bia),
        UUID.randomUUID(),
        aberta.negociacao(),
        AcaoDaChamada.ACEITAR);

    mvc.perform(
            post("/api/denuncias")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"motivo\":\"ASSEDIO\",\"contexto\":{\"tipo\":\"MENSAGEM_CONEXAO\",\"id\":\""
                        + msg.id()
                        + "\"}}"))
        .andExpect(status().isCreated());

    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", aberta.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("ENCERRADA");
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
    // Conexão e histórico permanecem preservados.
    assertThat(conexoes.ativaEntre(ana.id(), bia.id())).isPresent();
    assertThat(chatConexao.listar(conexao, sessao(ana), null, null, 20)).hasSize(1);

    // IMAGEM_ENCONTRO também corta chamada do encontro sem upload V7.
    ContaDeTeste c1 = conta("C1");
    ContaDeTeste c2 = conta("C2");
    String enc = entrarEncontro(c1, c2);
    mvc.perform(
            post("/api/encontro/imagens/consentimento")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(c1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/imagens/consentimento")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(c2))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isOk());
    var baos = new java.io.ByteArrayOutputStream();
    var img = new java.awt.image.BufferedImage(100, 100, java.awt.image.BufferedImage.TYPE_INT_RGB);
    javax.imageio.ImageIO.write(img, "png", baos);
    String envioImg =
        mvc.perform(
                multipart("/api/encontro/imagens")
                    .file(
                        new MockMultipartFile(
                            "imagem", "foto.png", "image/png", baos.toByteArray()))
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(c2)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String imagemId = JsonPath.read(envioImg, "$.imagem.id");

    VisaoDaChamada chamadaEnc =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.ENCONTRO, enc), sessao(c1), UUID.randomUUID());
    mvc.perform(
            post("/api/denuncias")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(c1))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"motivo\":\"ASSEDIO\",\"contexto\":{\"tipo\":\"IMAGEM_ENCONTRO\",\"id\":\""
                        + imagemId
                        + "\"}}"))
        .andExpect(status().isCreated());
    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", chamadaEnc.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("ENCERRADA");
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
  }

  @Test
  void rollbackDaDenunciaPreservaVoz() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessao(ana),
            UUID.randomUUID());
    long eventosAntes = contar("select count(*) from evento_conta");

    transacao.executeWithoutResult(status -> {
      denuncias.registrar(
          new NovaDenuncia(
              ana.id(),
              bia.id(),
              MotivoDenuncia.ASSEDIO,
              Optional.empty(),
              new ContextoDenuncia(TipoDeContextoDenuncia.CONEXAO, conexao.toString())));
      status.setRollbackOnly();
    });

    assertThat(contar("select count(*) from denuncia")).isZero();
    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", aberta.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("TOCANDO");
    assertThat(
            contar("select count(*) from ocupacao_voz where chamada_id = :id", aberta.chamadaId()))
        .isEqualTo(2);
    assertThat(contar("select count(*) from evento_conta")).isEqualTo(eventosAntes);
  }

  @Test
  void sessaoRevogadaNaoPersisteDenunciaECobreRegistrarDireto() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    UUID conexao = criarConexao(ana, bia);
    VisaoDaChamada aberta =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessao(ana),
            UUID.randomUUID());
    SessaoAtiva sessaoAna = sessao(ana);
    sessoes.sair(ana.id(), token(ana));

    // Reabre chamada só com Bia? Não, logout cortou a chamada de Ana; reabrimos uma nova com nova
    // sessão.
    String novoToken = sessoes.abrir(ana.id(), OrigemDeTeste.LOCAL);
    SessaoAtiva sessaoValida = sessoes.validar(novoToken, OrigemDeTeste.LOCAL).orElseThrow();
    VisaoDaChamada ativa =
        chamadas.abrir(
            new ContextoDeVoz(TipoDeContexto.CONEXAO, conexao.toString()),
            sessaoValida,
            UUID.randomUUID());

    // Tentativa com a sessão antiga revogada falha com 401 e não grava denúncia nem corta voz.
    assertThatThrownBy(() ->
            denuncias.denunciar(
                sessaoAna,
                MotivoDenuncia.ASSEDIO,
                null,
                new ContextoDenuncia(TipoDeContextoDenuncia.CONEXAO, conexao.toString())))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class, e -> assertThat(e.codigo()).isEqualTo(CodigoWeb.NAO_AUTENTICADO));
    assertThat(contar("select count(*) from denuncia")).isZero();
    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", ativa.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("TOCANDO");

    // Snapshot adulterado falha sem cortar voz.
    ContaDeTeste carol = conta("Carol");
    var msg = chatConexao.enviar(conexao, sessao(bia), "evidencia real", null);
    assertThatThrownBy(() ->
            denuncias.registrar(
                new NovaDenuncia(
                    ana.id(),
                    carol.id(),
                    MotivoDenuncia.ASSEDIO,
                    Optional.empty(),
                    new ContextoDenuncia(
                        TipoDeContextoDenuncia.MENSAGEM_CONEXAO, msg.id().toString()))))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            e -> assertThat(e.codigo()).isEqualTo(CodigoModeracao.CONTEXTO_INEXISTENTE));
    assertThat(contar("select count(*) from denuncia")).isZero();
    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", ativa.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("TOCANDO");

    // Registro direto válido corta a chamada do contexto denunciado.
    denuncias.registrar(
        new NovaDenuncia(
            ana.id(),
            bia.id(),
            MotivoDenuncia.ASSEDIO,
            Optional.empty(),
            new ContextoDenuncia(TipoDeContextoDenuncia.CONEXAO, conexao.toString())));
    assertThat(contar("select count(*) from denuncia")).isOne();
    assertThat(
            jdbc.sql("select estado from chamada_voz where id = :id")
                .param("id", ativa.chamadaId())
                .query(String.class)
                .single())
        .isEqualTo("ENCERRADA");
    assertThat(contar("select count(*) from ocupacao_voz")).isZero();
  }

  private String entrarEncontro(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String encontro = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    jdbc.sql("delete from fila_espera where conta_id in (:a, :b)")
        .param("a", ana.id().valor())
        .param("b", bia.id().valor())
        .update();
    return encontro;
  }

  private ContaDeTeste conta(String apelido) {
    return contas.criar(apelido, NASCIMENTO);
  }

  private UUID criarConexao(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String encontro = entrarEncontro(ana, bia);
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
}
