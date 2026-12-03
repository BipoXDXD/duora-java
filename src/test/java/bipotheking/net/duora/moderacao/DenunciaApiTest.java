package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.SuspensaoDeContas;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.sala.Fila;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class DenunciaApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private VetosDePar vetos;
  @Autowired private EntregaEspia espia;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private Fila fila;
  @Autowired private JsonMapper json;
  @Autowired private PlatformTransactionManager transacoes;
  @MockitoSpyBean private SuspensaoDeContas suspensao;

  private final List<UUID> imagensCriadas = new ArrayList<>();

  @BeforeEach
  void preparar() {
    espia.esquecer();
    reset(suspensao);
  }

  @AfterEach
  void limparModeracao() {
    reset(suspensao);
    for (UUID id : imagensCriadas) {
      armazem.apagar("encontro", id);
    }
    imagensCriadas.clear();
  }

  @Test
  void denunciarEncerraParaQuemDenunciou() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    denunciar(ana, "ASSEDIO", null, "ENCONTRO", encontroId)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.registrada").value(true))
        .andExpect(jsonPath("$.id").isString());

    assertThat(
            jdbc.sql("select motivo from encontro where id = :id")
                .param("id", UUID.fromString(encontroId))
                .query(String.class)
                .single())
        .isEqualTo("DENUNCIA");

    List<JsonNode> evAna = eventos(ana.id(), "encontro.encerrado");
    List<JsonNode> evBia = eventos(bia.id(), "encontro.encerrado");
    assertThat(evAna).hasSize(1);
    assertThat(evAna.getFirst().get("motivo").asString()).isEqualTo("DENUNCIA");
    assertThat(evAna.getFirst().get("decisao").asBoolean()).isFalse();
    assertThat(evBia).hasSize(1);
    assertThat(evBia.getFirst().get("motivo").asString()).isEqualTo("TERMINOU");
    assertThat(evBia.getFirst().get("decisao").asBoolean()).isTrue();
  }

  @Test
  void denunciarVetaOPar() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);

    denunciar(ana, "SPAM_OU_GOLPE", "Golpe no chat", "ENCONTRO", encontroId)
        .andExpect(status().isCreated());

    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).contains(MotivoVeto.DENUNCIA);
  }

  @Test
  void denunciadoVemDoServidor() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    String encontroId = entrarNoEncontro(ana, bia);

    String corpoComDenunciado =
        json.writeValueAsString(
            Map.of(
                "motivo", "ASSEDIO",
                "denunciado", carol.id().valor().toString(),
                "contexto", Map.of("tipo", "ENCONTRO", "id", encontroId)));

    mvc.perform(
            post("/api/denuncias")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpoComDenunciado))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.codigo").value("CORPO_INVALIDO"));

    assertThat(
            jdbc.sql("select count(*) from denuncia where denunciante = :id")
                .param("id", ana.id().valor())
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void contextoDeOutroParRecebe404() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    String encontroId = entrarNoEncontro(ana, bia);

    denunciar(carol, "ASSEDIO", null, "ENCONTRO", encontroId)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONTEXTO_INEXISTENTE"));
  }

  @Test
  void denunciarMensagemPropriaRecebe404() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    String msgId = enviarMensagem(ana, "msg-propria-0001", "minha mensagem");

    denunciar(ana, "ASSEDIO", null, "MENSAGEM_ENCONTRO", msgId)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONTEXTO_INEXISTENTE"));
  }

  @Test
  void denunciarImagemEscondeSoParaQuemDenunciou() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    UUID imagemId = enviarImagem(bia);

    denunciar(ana, "IMAGEM_SENSIVEL", null, "IMAGEM_ENCONTRO", imagemId.toString())
        .andExpect(status().isCreated());

    assertThat(
            jdbc.sql(
                    "select count(*) from imagem_oculta where imagem_id = :img and conta_id = :conta")
                .param("img", imagemId)
                .param("conta", ana.id().valor())
                .query(Long.class)
                .single())
        .isEqualTo(1L);
    assertThat(
            jdbc.sql(
                    "select count(*) from imagem_oculta where imagem_id = :img and conta_id = :conta")
                .param("img", imagemId)
                .param("conta", bia.id().valor())
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void pareceMenorSuspendeNaHora() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    ContaDeTeste carol = conta("Carol");
    String encontroId = entrarNoEncontro(ana, bia);
    espia.esquecer();
    espia.conectar(ana.id());
    espia.conectar(bia.id());

    denunciar(ana, "PARECE_MENOR", null, "ENCONTRO", encontroId).andExpect(status().isCreated());

    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", bia.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("SUSPENSA");
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isUnauthorized());
    assertThat(
            jdbc.sql("select motivo from encontro where id = :id")
                .param("id", UUID.fromString(encontroId))
                .query(String.class)
                .single())
        .isEqualTo("SUSPENSAO");
    assertThat(eventos(ana.id(), "encontro.encerrado").getFirst().get("decisao").asBoolean())
        .isFalse();
    assertThat(eventos(bia.id(), "encontro.encerrado").getFirst().get("decisao").asBoolean())
        .isFalse();

    // Também remove conta suspensa da fila de espera na mesma transação.
    fila.entrar(carol.id(), Optional.empty());
    assertThat(fila.estado(carol.id())).isPresent();
    suspensao.suspender(carol.id(), "parece menor de idade");
    assertThat(fila.estado(carol.id())).isEmpty();
  }

  @Test
  void repetirNaoDuplica() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);

    MvcResult primeira =
        denunciar(ana, "OUTRO", "Primeiro detalhe", "ENCONTRO", encontroId)
            .andExpect(status().isCreated())
            .andReturn();
    MvcResult segunda =
        denunciar(ana, "OUTRO", "Segundo detalhe", "ENCONTRO", encontroId)
            .andExpect(status().isCreated())
            .andReturn();

    String id1 = json.readTree(primeira.getResponse().getContentAsString()).get("id").asString();
    String id2 = json.readTree(segunda.getResponse().getContentAsString()).get("id").asString();
    assertThat(id2).isEqualTo(id1);
    assertThat(
            jdbc.sql("select count(*) from denuncia where denunciante = :id")
                .param("id", ana.id().valor())
                .query(Long.class)
                .single())
        .isEqualTo(1L);
  }

  @Test
  void decimaPrimeiraEm1hRecebe429() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    entrarNoEncontro(ana, bia);
    List<String> msgs = new ArrayList<>();
    for (int i = 0; i < 11; i++) {
      if (i > 0 && i % 4 == 0) {
        relogio.avancar(Duration.ofSeconds(11));
      }
      msgs.add(enviarMensagem(bia, "chave-msg-lim-" + i, "mensagem " + i));
    }

    for (int i = 0; i < 10; i++) {
      denunciar(ana, "SPAM_OU_GOLPE", null, "MENSAGEM_ENCONTRO", msgs.get(i))
          .andExpect(status().isCreated());
    }
    denunciar(ana, "SPAM_OU_GOLPE", null, "MENSAGEM_ENCONTRO", msgs.get(10))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_TAXA"));
  }

  @Test
  void detalheCom501Recebe422() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);

    denunciar(ana, "OUTRO", "a".repeat(501), "ENCONTRO", encontroId)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("TEXTO_INVALIDO"));

    denunciar(ana, "OUTRO", "a".repeat(500), "ENCONTRO", encontroId)
        .andExpect(status().isCreated());
  }

  @Test
  void falhaNaSuspensaoDesfazADenuncia() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);

    doThrow(new IllegalStateException("falha simulada")).when(suspensao).suspender(any(), any());

    denunciar(ana, "PARECE_MENOR", null, "ENCONTRO", encontroId)
        .andExpect(status().isInternalServerError());

    assertThat(
            jdbc.sql("select count(*) from denuncia where denunciante = :id")
                .param("id", ana.id().valor())
                .query(Long.class)
                .single())
        .isZero();
    assertThat(vetos.motivo(ParDeContas.de(ana.id(), bia.id()))).isEmpty();
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", bia.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("ATIVA");
    assertThat(
            jdbc.sql("select encerrado_em is null from encontro where id = :id")
                .param("id", UUID.fromString(encontroId))
                .query(Boolean.class)
                .single())
        .isTrue();
  }

  @Test
  void planosDeConsultaUsamIndice() throws Exception {
    ContaDeTeste ana = conta("Ana");
    ContaDeTeste bia = conta("Bia");
    String encontroId = entrarNoEncontro(ana, bia);
    denunciar(ana, "OUTRO", null, "ENCONTRO", encontroId).andExpect(status().isCreated());

    TransactionTemplate tx = new TransactionTemplate(transacoes);
    tx.executeWithoutResult(status -> {
      jdbc.sql("set local enable_seqscan = off").update();
      List<String> planoPorContexto =
          jdbc.sql(
                  """
                  explain (format text)
                  select id from denuncia
                  where denunciante = :denunciante
                    and contexto_tipo = 'ENCONTRO'
                    and contexto_ref = :ref
                  """)
              .param("denunciante", ana.id().valor())
              .param("ref", encontroId)
              .query(String.class)
              .list();
      List<String> planoBloqueio =
          jdbc.sql(
                  """
                  explain (format text)
                  select 1 from bloqueio
                  where (quem = :a and alvo = :b) or (quem = :b and alvo = :a)
                  """)
              .param("a", ana.id().valor())
              .param("b", bia.id().valor())
              .query(String.class)
              .list();
      assertThat(String.join("\n", planoPorContexto)).contains("Index");
      assertThat(String.join("\n", planoBloqueio)).contains("Index");
    });
  }

  private ResultActions denunciar(
      ContaDeTeste conta, String motivo, String detalhe, String tipoContexto, String idContexto)
      throws Exception {
    Map<String, Object> payload = new java.util.LinkedHashMap<>();
    payload.put("motivo", motivo);
    if (detalhe != null) {
      payload.put("detalhe", detalhe);
    }
    payload.put("contexto", Map.of("tipo", tipoContexto, "id", idContexto));
    return mvc.perform(
        post("/api/denuncias")
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(payload)));
  }

  private String entrarNoEncontro(ContaDeTeste a, ContaDeTeste b) throws Exception {
    String id = pares.parear(a, b);
    mvc.perform(get("/api/encontro").cookie(cookie(a))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(b))).andExpect(status().isOk());
    return id;
  }

  private String enviarMensagem(ContaDeTeste conta, String chave, String texto) throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/encontro/mensagens")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .header("Idempotency-Key", chave)
                    .cookie(cookie(conta))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("texto", texto))))
            .andExpect(status().isCreated())
            .andReturn();
    return json.readTree(res.getResponse().getContentAsString()).get("id").asString();
  }

  private void habilitarImagens(ContaDeTeste a, ContaDeTeste b) throws Exception {
    for (ContaDeTeste c : List.of(a, b)) {
      mvc.perform(
              post("/api/encontro/imagens/consentimento")
                  .header(MesmaOrigem.CABECALHO, "1")
                  .cookie(cookie(c))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"aceito\":true}"))
          .andExpect(status().isOk());
    }
  }

  private UUID enviarImagem(ContaDeTeste conta) throws Exception {
    MockMultipartFile arquivo =
        new MockMultipartFile(
            "imagem", "retrato.jpg", "image/jpeg", FotosDeTeste.fixture(FotosDeTeste.RETRATO));
    MvcResult res =
        mvc.perform(
                multipart("/api/encontro/imagens")
                    .file(arquivo)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(conta)))
            .andExpect(status().isCreated())
            .andReturn();
    UUID id =
        UUID.fromString(
            json.readTree(res.getResponse().getContentAsString())
                .get("imagem")
                .get("id")
                .asString());
    imagensCriadas.add(id);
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
