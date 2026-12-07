package bipotheking.net.duora.sala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.encontro.SalasDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.game.Praia;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O encontro privado por convite, com as salas de verdade e no máximo um encontro ocupando vaga. As
 * salas ficam em memória e o contexto é dividido entre os testes: cada teste começa sem nenhuma.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "duora.encontros.maximo-simultaneos=1")
@Import(EntregaEspia.class)
class EncontroPrivadoApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 4);
  private static final String TERRACO = "{\"cenario\":\"terraco\"}";

  @Autowired private ContasDeTeste contas;
  @Autowired private SalasDeTeste salas;
  @Autowired private EntregaEspia espia;
  @Autowired private AberturaDeEncontro encontros;
  @Autowired private OcupacaoDeEncontros ocupacao;
  @Autowired private VetosDePar vetos;
  @Autowired private HistoricoDeCenarios historico;
  @Autowired private JsonMapper json;

  @BeforeEach
  void preparar() {
    salas.esquecerTodas();
    espia.esquecer();
  }

  @Test
  void cenariosTrazOsSorteaveis() throws Exception {
    ContaDeTeste ana = pronta("Ana");

    String corpo =
        mvc.perform(get("/api/encontros/privados/cenarios").cookie(cookieDe(ana)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(json.readTree(corpo))
        .isEqualTo(
            json.readTree(
                "{\"cenarios\":[{\"id\":\"terraco\",\"nome\":\""
                    + Terraco.CENARIO.nome()
                    + "\"},{\"id\":\"praia\",\"nome\":\""
                    + Praia.CENARIO.nome()
                    + "\"}]}"));
  }

  @Test
  void criarDevolve201ComEncontroConviteECenario() throws Exception {
    ContaDeTeste ana = pronta("Ana");

    JsonNode criado = lerJson(criar(ana, TERRACO, null).andExpect(status().isCreated()));

    assertThat(criado.propertyNames())
        .containsExactlyInAnyOrder("encontroId", "convite", "cenario");
    assertThat(criado.get("encontroId").asString()).isNotBlank();
    assertThat(criado.get("convite").asString()).isNotBlank();
    assertThat(criado.get("cenario").asString()).isEqualTo(Terraco.ID);
  }

  @Test
  void criarSemCenarioSorteiaUmSorteavel() throws Exception {
    ContaDeTeste ana = pronta("Ana");

    criar(ana, "{\"cenario\":null}", null)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.cenario", Matchers.in(List.of(Terraco.ID, Praia.ID))));
  }

  @Test
  void cenarioForaDosSorteaveisRecebe422CenarioInvalido() throws Exception {
    ContaDeTeste ana = pronta("Ana");

    criar(ana, "{\"cenario\":\"lua\"}", null)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("CENARIO_INVALIDO"));

    assertThat(encontros.encontroAtivoDe(ana.id())).isEmpty();
  }

  @Test
  void semPerfilRecebe422PerfilIncompleto() throws Exception {
    ContaDeTeste semPerfil = contas.criarVerificada();

    criar(semPerfil, TERRACO, null)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("PERFIL_INCOMPLETO"));
  }

  @Test
  void contaPausadaPodeCriarEEntrar() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    pausar(ana);
    pausar(bruno);

    String convite = conviteDe(criar(ana, TERRACO, null).andExpect(status().isCreated()));

    entrar(bruno, convite, null).andExpect(status().isOk());
  }

  @Test
  void visaoDoCriadorTrazConviteEEncontroId() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    JsonNode criado = lerJson(criar(ana, TERRACO, null).andExpect(status().isCreated()));
    String encontroId = criado.get("encontroId").asString();

    assento(ana, encontroId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.convite").value(criado.get("convite").asString()))
        .andExpect(jsonPath("$.encontroId").value(encontroId));
  }

  @Test
  void convidadoEntraEOsDoisTemOMesmoEncontroECenario() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    JsonNode criado = lerJson(criar(ana, TERRACO, null).andExpect(status().isCreated()));
    String encontroId = criado.get("encontroId").asString();

    JsonNode entrada =
        lerJson(entrar(bruno, criado.get("convite").asString(), null).andExpect(status().isOk()));

    assertThat(entrada.propertyNames()).containsExactlyInAnyOrder("encontroId", "cenario");
    assertThat(entrada.get("encontroId").asString()).isEqualTo(encontroId);
    assertThat(entrada.get("cenario").asString()).isEqualTo(Terraco.ID);
    JsonNode deBruno = lerJson(assento(bruno, encontroId).andExpect(status().isOk()));
    JsonNode deAna = lerJson(assento(ana, encontroId).andExpect(status().isOk()));
    assertThat(deBruno.get("encontroId").asString()).isEqualTo(encontroId);
    assertThat(deAna.get("encontroId").asString()).isEqualTo(encontroId);
    assertThat(deBruno.get("cenario").asString()).isEqualTo(Terraco.ID);
    assertThat(deAna.get("cenario").asString()).isEqualTo(Terraco.ID);
  }

  @Test
  void conviteSaiDaVisaoDoCriadorDepoisDaEntrada() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    JsonNode criado = lerJson(criar(ana, TERRACO, null).andExpect(status().isCreated()));
    String encontroId = criado.get("encontroId").asString();
    entrar(bruno, criado.get("convite").asString(), null).andExpect(status().isOk());
    assento(bruno, encontroId).andExpect(status().isOk());

    JsonNode deAna = lerJson(assento(ana, encontroId).andExpect(status().isOk()));

    assertThat(deAna.get("parceiro").get("nome").asString()).isEqualTo("Bruno");
    assertThat(deAna.get("convite").isNull()).isTrue();
  }

  @Test
  void conviteEDeUsoUnico() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    ContaDeTeste carla = pronta("Carla");
    String convite = conviteDe(criar(ana, TERRACO, null).andExpect(status().isCreated()));
    entrar(bruno, convite, null).andExpect(status().isOk());

    String corpo =
        entrar(carla, convite, null)
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(corpo).doesNotContain("Ana").doesNotContain("Bruno");
  }

  @Test
  void criadorAbrindoOProprioConviteRecebe422() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    String convite = conviteDe(criar(ana, TERRACO, null).andExpect(status().isCreated()));

    entrar(ana, convite, null)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("CONVITE_PROPRIO"));
  }

  @Test
  void parVetadoPorNaoRecebeOMesmoCorpoDeTokenInexistente() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    String convite = conviteDe(criar(ana, TERRACO, null).andExpect(status().isCreated()));
    vetos.vetar(ParDeContas.de(ana.id(), bruno.id()), MotivoVeto.NAO);

    MockHttpServletResponse vetado = entrar(bruno, convite, null).andReturn().getResponse();
    MockHttpServletResponse inexistente =
        entrar(bruno, "convite-que-nao-existe", null).andReturn().getResponse();

    assertThat(vetado.getStatus()).isEqualTo(404);
    assertThat(inexistente.getStatus()).isEqualTo(404);
    assertThat(vetado.getContentAsByteArray()).isEqualTo(inexistente.getContentAsByteArray());
  }

  @Test
  void paresConectadosPodemUsarConvite() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    String convite = conviteDe(criar(ana, TERRACO, null).andExpect(status().isCreated()));
    vetos.vetar(ParDeContas.de(ana.id(), bruno.id()), MotivoVeto.CONECTADOS);

    entrar(bruno, convite, null).andExpect(status().isOk());
  }

  @Test
  void conviteAbertoNaoOcupaVaga() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste carla = pronta("Carla");
    criar(ana, TERRACO, null).andExpect(status().isCreated());

    entrarNaFila(carla)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("AGUARDANDO_COMPATIVEL"));
  }

  @Test
  void capacidadeCheiaRecebe503ComRetryAfter60EConviteSegueValendo() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    ContaDeTeste carla = pronta("Carla");
    ContaDeTeste davi = pronta("Davi");
    String primeiro = conviteDe(criar(ana, TERRACO, null).andExpect(status().isCreated()));
    String ocupado = idDe(entrar(bruno, primeiro, null).andExpect(status().isOk()));
    String segundo = conviteDe(criar(carla, TERRACO, null).andExpect(status().isCreated()));

    entrar(davi, segundo, null)
        .andExpect(status().isServiceUnavailable())
        .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
        .andExpect(jsonPath("$.codigo").value("CAPACIDADE_CHEIA"));

    encontros.cancelar(ocupado);
    entrar(davi, segundo, null).andExpect(status().isOk());
  }

  @Test
  void jaEmEncontroRecebe409() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    String convite = conviteDe(criar(ana, TERRACO, null).andExpect(status().isCreated()));
    entrar(bruno, convite, null).andExpect(status().isOk());

    criar(bruno, TERRACO, null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("JA_EM_ENCONTRO"));
  }

  @Test
  void quemEstaNaFilaECriaConviteSaiDaFila() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    entrarNaFila(ana).andExpect(status().isOk());

    criar(ana, TERRACO, null).andExpect(status().isCreated());

    assertThat(linhasNaFila(ana)).isZero();
  }

  @Test
  void mesmaIdempotencyKeyAoEntrarDevolveAMesmaRespostaSemOutroEncontro() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    String convite = conviteDe(criar(ana, TERRACO, null).andExpect(status().isCreated()));
    String primeira =
        entrar(bruno, convite, "chave-entrar-1")
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    String segunda =
        entrar(bruno, convite, "chave-entrar-1")
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(segunda).isEqualTo(primeira);
    assertThat(ocupacao.ativos()).isEqualTo(1);
  }

  @Test
  void mesmaIdempotencyKeyAoCriarDevolveOMesmoConvite() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    String primeira =
        criar(ana, TERRACO, "chave-criar-1")
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

    String segunda =
        criar(ana, TERRACO, "chave-criar-1")
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(segunda).isEqualTo(primeira);
  }

  @Test
  void quartoConviteDoDiaDeContaNovaRecebe429() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    for (int i = 0; i < 3; i++) {
      encontros.cancelar(idDe(criar(ana, TERRACO, null).andExpect(status().isCreated())));
    }

    criar(ana, TERRACO, null)
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_CONTA_NOVA"));

    assertThat(encontros.encontroAtivoDe(ana.id())).isEmpty();
  }

  @Test
  void historicoRegistraOsDois() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bruno = pronta("Bruno");
    String convite = conviteDe(criar(ana, TERRACO, null).andExpect(status().isCreated()));

    entrar(bruno, convite, null).andExpect(status().isOk());

    assertThat(historico.jogados(ana.id())).containsExactly(Terraco.ID);
    assertThat(historico.jogados(bruno.id())).containsExactly(Terraco.ID);
  }

  @Test
  void conviteDeContaDeTesteRecusaContaReal() throws Exception {
    ContaDeTeste teste = pronta("Teste");
    ContaDeTeste outraTeste = pronta("Teste2");
    ContaDeTeste real = contas.criarReal("Real", NASCIMENTO);
    String convite = conviteDe(criar(teste, TERRACO, null).andExpect(status().isCreated()));

    entrar(real, convite, null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));

    entrar(outraTeste, convite, null).andExpect(status().isOk());
  }

  @Test
  void conviteDeContaRealRecusaContaDeTeste() throws Exception {
    ContaDeTeste real = contas.criarReal("Real", NASCIMENTO);
    ContaDeTeste outraReal = contas.criarReal("Real2", NASCIMENTO);
    ContaDeTeste teste = pronta("Teste");
    String convite = conviteDe(criar(real, TERRACO, null).andExpect(status().isCreated()));

    entrar(teste, convite, null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));

    entrar(outraReal, convite, null).andExpect(status().isOk());
  }

  private ContaDeTeste pronta(String apelido) {
    return contas.criar(apelido, NASCIMENTO);
  }

  private ResultActions criar(ContaDeTeste conta, String corpo, @Nullable String chave)
      throws Exception {
    return mvc.perform(
        comChave(post("/api/encontros/privados"), chave)
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(corpo)
            .cookie(cookieDe(conta)));
  }

  private ResultActions entrar(ContaDeTeste conta, String convite, @Nullable String chave)
      throws Exception {
    return mvc.perform(
        comChave(post("/api/encontros/privados/entrar"), chave)
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("convite", convite)))
            .cookie(cookieDe(conta)));
  }

  private ResultActions assento(ContaDeTeste conta, String encontroId) throws Exception {
    return mvc.perform(
        post("/api/encontros/{id}/assento", encontroId)
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookieDe(conta)));
  }

  private ResultActions entrarNaFila(ContaDeTeste conta) throws Exception {
    return mvc.perform(
        post("/api/fila")
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}")
            .cookie(cookieDe(conta)));
  }

  private void pausar(ContaDeTeste conta) throws Exception {
    mvc.perform(
            post("/api/perfil/pausa").header(MesmaOrigem.CABECALHO, "1").cookie(cookieDe(conta)))
        .andExpect(status().isNoContent());
  }

  private static MockHttpServletRequestBuilder comChave(
      MockHttpServletRequestBuilder pedido, @Nullable String chave) {
    return chave == null ? pedido : pedido.header("Idempotency-Key", chave);
  }

  private JsonNode lerJson(ResultActions resposta) throws Exception {
    return json.readTree(resposta.andReturn().getResponse().getContentAsString());
  }

  private String conviteDe(ResultActions resposta) throws Exception {
    return lerJson(resposta).get("convite").asString();
  }

  private String idDe(ResultActions resposta) throws Exception {
    return lerJson(resposta).get("encontroId").asString();
  }

  private long linhasNaFila(ContaDeTeste conta) {
    return jdbc.sql("select count(*) from fila_espera where conta_id = :conta")
        .param("conta", conta.id().valor())
        .query(Long.class)
        .single();
  }

  private static Cookie cookieDe(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
