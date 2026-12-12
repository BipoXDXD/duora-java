package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class DecisaoApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private FotosDeTeste fotos;
  @Autowired private Conexoes conexoes;
  @Autowired private PrazoDeDecisao prazoDeDecisao;
  @Autowired private VetosDePar vetos;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private EntregaEspia espia;
  @Autowired private JsonMapper json;
  @Autowired private PlatformTransactionManager transacoes;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void simMutuoCriaConexaoEAvisaOsDois() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    fotos.enviarAprovada(ana.id());
    fotos.enviarAprovada(bia.id());
    String encontroId = encontroEncerradoPorAcordo(ana, bia);
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    responder(ana, encontroId, "SIM", "chave-sim-ana").andExpect(status().isOk());
    assertThat(eventos(ana.id(), Decisoes.EVENTO_CONEXAO_CRIADA)).isEmpty();
    assertThat(conexoes.ativaEntre(ana.id(), bia.id())).isEmpty();

    responder(bia, encontroId, "SIM", "chave-sim-bia").andExpect(status().isOk());

    Conexao criada = conexoes.ativaEntre(ana.id(), bia.id()).orElseThrow();
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.CONECTADOS);

    List<JsonNode> evAna = eventos(ana.id(), Decisoes.EVENTO_CONEXAO_CRIADA);
    List<JsonNode> evBia = eventos(bia.id(), Decisoes.EVENTO_CONEXAO_CRIADA);
    assertThat(evAna).hasSize(1);
    assertThat(evBia).hasSize(1);
    assertThat(evAna.getFirst().get("conexaoId").asString()).isEqualTo(criada.id().toString());
    assertThat(evAna.getFirst().get("apelido").asString()).isEqualTo("Bia");
    assertThat(evAna.getFirst().get("fotoBorradaUrl").asString()).endsWith("/borrada");
    assertThat(evBia.getFirst().get("conexaoId").asString()).isEqualTo(criada.id().toString());
    assertThat(evBia.getFirst().get("apelido").asString()).isEqualTo("Ana");
    assertThat(evBia.getFirst().get("fotoBorradaUrl").asString()).endsWith("/borrada");
  }

  /** O aviso nasce no pedido de uma pessoa e chega às duas: cada uma lê no idioma da conta dela. */
  @Test
  void conexaoSemPerfilAvisaCadaPessoaNoIdiomaDela() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    contas.usarIngles(ana.id());
    String encontroId = encontroEncerradoPorAcordo(ana, bia);
    jdbc.sql("delete from perfil where conta_id in (:a, :b)")
        .param("a", ana.id().valor())
        .param("b", bia.id().valor())
        .update();

    responder(ana, encontroId, "SIM", "chave-idioma-ana").andExpect(status().isOk());
    responder(bia, encontroId, "SIM", "chave-idioma-bia").andExpect(status().isOk());

    assertThat(eventos(ana.id(), Decisoes.EVENTO_CONEXAO_CRIADA))
        .singleElement()
        .satisfies(evento -> assertThat(evento.get("apelido").asString()).isEqualTo("Someone"));
    assertThat(eventos(bia.id(), Decisoes.EVENTO_CONEXAO_CRIADA))
        .singleElement()
        .satisfies(evento -> assertThat(evento.get("apelido").asString()).isEqualTo("Pessoa"));
  }

  @Test
  void simENaoNaoCriaNadaENaoAvisa() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    responder(ana, encontroId, "SIM", "chave-sn-ana").andExpect(status().isOk());
    responder(bia, encontroId, "NAO", "chave-sn-bia").andExpect(status().isOk());

    assertThat(conexoes.ativaEntre(ana.id(), bia.id())).isEmpty();
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.NAO);
    assertThat(eventos(ana.id(), Decisoes.EVENTO_CONEXAO_CRIADA)).isEmpty();
    assertThat(eventos(bia.id(), Decisoes.EVENTO_CONEXAO_CRIADA)).isEmpty();
  }

  @Test
  void respostaIdenticaParaSimNaoEOutro() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String eSim = encontroEncerradoPorAcordo(ana, bia);
    MvcResult resSim =
        responder(ana, eSim, "SIM", "chave-id-sim").andExpect(status().isOk()).andReturn();
    responder(bia, eSim, "NAO", "chave-id-limpa-1").andExpect(status().isOk());

    ContaDeTeste carol = conta("Carol");
    ContaDeTeste davi = conta("Davi");
    String eNao = encontroEncerradoPorAcordo(carol, davi);
    MvcResult resNao =
        responder(carol, eNao, "NAO", "chave-id-nao").andExpect(status().isOk()).andReturn();

    ContaDeTeste eva = conta("Eva");
    ContaDeTeste feo = conta("Feo");
    String eOutro = encontroEncerradoPorAcordo(eva, feo);
    MvcResult resOutro =
        responder(eva, eOutro, "OUTRO_ENCONTRO", "chave-id-outro")
            .andExpect(status().isOk())
            .andReturn();

    byte[] bytesSim = resSim.getResponse().getContentAsByteArray();
    assertThat(resNao.getResponse().getContentAsByteArray()).isEqualTo(bytesSim);
    assertThat(resOutro.getResponse().getContentAsByteArray()).isEqualTo(bytesSim);
  }

  @Test
  void getNuncaMostraARespostaDoOutro() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);

    responder(ana, encontroId, "SIM", "chave-get-ana").andExpect(status().isOk());

    MvcResult visaoBia =
        mvc.perform(get("/api/encontros/" + encontroId + "/decisao").cookie(cookie(bia)))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode jsonBia = json.readTree(visaoBia.getResponse().getContentAsString());
    assertThat(jsonBia.propertyNames()).containsExactlyInAnyOrder("minhaResposta", "prazo");
    assertThat(jsonBia.get("minhaResposta").isNull()).isTrue();
    assertThat(jsonBia.get("prazo").isString()).isTrue();

    MvcResult visaoAna =
        mvc.perform(get("/api/encontros/" + encontroId + "/decisao").cookie(cookie(ana)))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode jsonAna = json.readTree(visaoAna.getResponse().getContentAsString());
    assertThat(jsonAna.propertyNames()).containsExactlyInAnyOrder("minhaResposta", "prazo");
    assertThat(jsonAna.get("minhaResposta").asString()).isEqualTo("SIM");
  }

  @Test
  void semDecisaoEm24hContaComoNao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);
    responder(ana, encontroId, "SIM", "chave-24h-ana").andExpect(status().isOk());

    relogio.avancar(Duration.ofHours(23).plusMinutes(59));
    assertThat(prazoDeDecisao.executar()).isZero();
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).isEmpty();

    relogio.avancar(Duration.ofMinutes(1));
    assertThat(prazoDeDecisao.executar()).isEqualTo(1);
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.SEM_DECISAO);
    assertThat(conexoes.ativaEntre(ana.id(), bia.id())).isEmpty();
  }

  @Test
  void outroEncontroDosDoisNaoVeta() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);

    responder(ana, encontroId, "OUTRO_ENCONTRO", "chave-oe-1").andExpect(status().isOk());
    responder(bia, encontroId, "OUTRO_ENCONTRO", "chave-oe-2").andExpect(status().isOk());

    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).isEmpty();
    assertThat(conexoes.ativaEntre(ana.id(), bia.id())).isEmpty();
  }

  @Test
  void simSimultaneoCriaUmaConexaoSo() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);

    CountDownLatch prontas = new CountDownLatch(2);
    CountDownLatch largada = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Callable<Integer> envioAna =
          () -> {
            prontas.countDown();
            largada.await();
            return responder(ana, encontroId, "SIM", "chave-conc-ana")
                .andReturn()
                .getResponse()
                .getStatus();
          };
      Callable<Integer> envioBia =
          () -> {
            prontas.countDown();
            largada.await();
            return responder(bia, encontroId, "SIM", "chave-conc-bia")
                .andReturn()
                .getResponse()
                .getStatus();
          };
      Future<Integer> fA = executor.submit(envioAna);
      Future<Integer> fB = executor.submit(envioBia);
      prontas.await();
      largada.countDown();
      assertThat(fA.get()).isEqualTo(200);
      assertThat(fB.get()).isEqualTo(200);
    }

    assertThat(conexoes.ativaEntre(ana.id(), bia.id())).isPresent();
    assertThat(
            jdbc.sql("select count(*) from conexao where encontro_id = :id")
                .param("id", UUID.fromString(encontroId))
                .query(Long.class)
                .single())
        .isEqualTo(1L);
  }

  @Test
  void segundaRespostaRecebe409() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);

    responder(ana, encontroId, "SIM", "chave-dupl-1").andExpect(status().isOk());
    responder(ana, encontroId, "NAO", "chave-dupl-2")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("DECISAO_JA_REGISTRADA"));
  }

  @Test
  void mesmaChaveDevolveAMesmaResposta() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);

    MvcResult primeira =
        responder(ana, encontroId, "SIM", "chave-idem-0001").andExpect(status().isOk()).andReturn();
    MvcResult segunda =
        responder(ana, encontroId, "SIM", "chave-idem-0001").andExpect(status().isOk()).andReturn();

    assertThat(segunda.getResponse().getContentAsByteArray())
        .isEqualTo(primeira.getResponse().getContentAsByteArray());
    assertThat(
            jdbc.sql("select count(*) from decisao_encontro where encontro_id = :id")
                .param("id", UUID.fromString(encontroId))
                .query(Long.class)
                .single())
        .isEqualTo(1L);
  }

  @Test
  void terceiroRecebe404() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);

    mvc.perform(get("/api/encontros/" + encontroId + "/decisao").cookie(cookie(carol)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("DECISAO_INEXISTENTE"));

    responder(carol, encontroId, "SIM", "chave-terceiro")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("DECISAO_INEXISTENTE"));
  }

  @Test
  void encontroCanceladoNaoTemDecisao() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = pares.parear(ana, bia);
    // Só Ana entra; passados 61 s o encontro é CANCELADO antes de EmAndamento.
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    relogio.avancar(Duration.ofSeconds(65));
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isNoContent());

    mvc.perform(get("/api/encontros/" + encontroId + "/decisao").cookie(cookie(ana)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("DECISAO_INEXISTENTE"));
    responder(ana, encontroId, "SIM", "chave-cancelado")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("DECISAO_INEXISTENTE"));
  }

  @Test
  void excluirContaDesfazConexoes() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);
    responder(ana, encontroId, "SIM", "chave-ex-a").andExpect(status().isOk());
    responder(bia, encontroId, "SIM", "chave-ex-b").andExpect(status().isOk());

    assertThat(conexoes.ativaEntre(ana.id(), bia.id())).isPresent();

    exclusao.excluir(ana.id(), true);

    assertThat(conexoes.ativasDe(bia.id())).isEmpty();
    assertThat(
            jdbc.sql("select count(*) from decisao_encontro where conta_id = :id")
                .param("id", ana.id().valor())
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void planosDeConsultaUsamIndice() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = encontroEncerradoPorAcordo(ana, bia);
    responder(ana, encontroId, "SIM", "chave-exp-a").andExpect(status().isOk());
    responder(bia, encontroId, "SIM", "chave-exp-b").andExpect(status().isOk());

    TransactionTemplate tx = new TransactionTemplate(transacoes);
    tx.executeWithoutResult(status -> {
      jdbc.sql("set local enable_seqscan = off").update();
      List<String> planoVencidas =
          jdbc.sql(
                  """
                  explain (format text)
                  select encontro_id from janela_decisao
                  where not concluida and prazo <= :agora
                  order by prazo asc
                  limit 100
                  """)
              .param("agora", INICIO.atOffset(java.time.ZoneOffset.UTC))
              .query(String.class)
              .list();
      List<String> planoConexaoPar =
          jdbc.sql(
                  """
                  explain (format text)
                  select id from conexao
                  where desfeita_em is null and conta_menor = :menor and conta_maior = :maior
                  """)
              .param("menor", ParDeContas.de(ana.id(), bia.id()).menor().valor())
              .param("maior", ParDeContas.de(ana.id(), bia.id()).maior().valor())
              .query(String.class)
              .list();
      List<String> planoDecisoesConta =
          jdbc.sql(
                  """
                  explain (format text)
                  delete from decisao_encontro where conta_id = :conta
                  """)
              .param("conta", ana.id().valor())
              .query(String.class)
              .list();
      assertThat(String.join("\n", planoVencidas)).contains("Index");
      assertThat(String.join("\n", planoConexaoPar)).contains("Index");
      assertThat(String.join("\n", planoDecisoesConta)).contains("Index");
    });
  }

  private ResultActions responder(
      ContaDeTeste conta, String encontroId, String resposta, String chave) throws Exception {
    return mvc.perform(
        post("/api/encontros/" + encontroId + "/decisao")
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", chave)
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("resposta", resposta))));
  }

  private String encontroEncerradoPorAcordo(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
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
    return contas.criar(apelido, NASCIMENTO);
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }

  private List<JsonNode> eventos(ContaId conta, String nome) {
    return jdbc
        .sql(
            """
            select dados::text from evento_conta
            where conta_id = :conta and nome = :nome
            order by seq
            """)
        .param("conta", conta.valor())
        .param("nome", nome)
        .query(String.class)
        .list()
        .stream()
        .map(json::readTree)
        .toList();
  }
}
