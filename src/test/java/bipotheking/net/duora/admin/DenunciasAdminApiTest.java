package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class DenunciasAdminApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private DespachanteDaOutbox outbox;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private JsonMapper json;

  private final List<UUID> imagensCriadas = new ArrayList<>();

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @AfterEach
  void limparImagens() {
    for (UUID id : imagensCriadas) {
      armazem.apagar("encontro", id);
      armazem.apagar("moderacao", id);
    }
    imagensCriadas.clear();
  }

  @Test
  void chavesDoDetalheSaoExatamenteAsDoRecordENaoVazaEmailOuNascimento() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste ana =
        contas.criarComEmail(EstadoConta.ATIVA, "ana-canario@real.duora.invalid", NASCIMENTO);
    ContaDeTeste bia =
        contas.criarComEmail(EstadoConta.ATIVA, "bia-canario@real.duora.invalid", NASCIMENTO);
    inserirPerfil(ana, "Ana");
    inserirPerfil(bia, "Bia");

    String encontroId = entrarNoEncontro(ana, bia);
    enviarMensagem(ana, "chave-ana", "canario-mensagem-denunciante");
    enviarMensagem(bia, "chave-bia", "mensagem-bia-https://golpe.example/x");

    UUID denunciaId = denunciar(ana, "ASSEDIO", "ENCONTRO", encontroId);

    String corpo =
        mvc.perform(get("/api/admin/denuncias/{id}", denunciaId).cookie(cookie(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode node = json.readTree(corpo);
    assertThat(chaves(node))
        .containsExactlyInAnyOrder(
            "id",
            "motivo",
            "severidade",
            "origem",
            "detalhe",
            "denunciadoApelido",
            "denunciadoFotoBorrada",
            "denuncianteApelido",
            "situacaoDoDenunciado",
            "outrasPendentesContraODenunciado",
            "criadaEm",
            "prazo",
            "vencida",
            "clipeDuracaoMs",
            "conteudo");
    assertThat(corpo)
        .doesNotContain("ana-canario@real.duora.invalid")
        .doesNotContain("bia-canario@real.duora.invalid")
        .doesNotContain("1993-07-15")
        .doesNotContain("canario-mensagem-denunciante");
  }

  @Test
  void cabecalhosDaImagemDoAdminEImagemDeOutraDenunciaRecebe404() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criar("Carol", NASCIMENTO);
    ContaDeTeste davi = contas.criar("Davi", NASCIMENTO);

    entrarNoEncontro(ana, bia);
    habilitarImagens(ana, bia);
    UUID imagemId = enviarImagem(bia);
    UUID denunciaComImagem =
        denunciar(ana, "IMAGEM_SENSIVEL", "IMAGEM_ENCONTRO", imagemId.toString());
    assertThat(outbox.despacharAgora()).isEqualTo(1);

    String encontroOutra = entrarNoEncontro(carol, davi);
    UUID outraDenuncia = denunciar(carol, "OUTRO", "ENCONTRO", encontroOutra);

    mvc.perform(
            get("/api/admin/denuncias/{id}/imagens/{img}/borrada", denunciaComImagem, imagemId)
                .cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/webp"))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, no-store"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline"));

    mvc.perform(
            get("/api/admin/denuncias/{id}/imagens/{img}/nitida", denunciaComImagem, imagemId)
                .cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/webp"));

    mvc.perform(
            get("/api/admin/denuncias/{id}/imagens/{img}/borrada", outraDenuncia, imagemId)
                .cookie(cookie(admin)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("IMAGEM_INEXISTENTE"));

    mvc.perform(
            get("/api/admin/denuncias/{id}/imagens/{img}/original", denunciaComImagem, imagemId)
                .cookie(cookie(admin)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("IMAGEM_INEXISTENTE"));
  }

  @Test
  void paginaInvalidaRecebe422EDenunciaInexistenteRecebe404EComumRecebe403() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste comum = contas.criar("Comum", NASCIMENTO);

    mvc.perform(get("/api/admin/denuncias").param("pagina", "-1").cookie(cookie(admin)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("PAGINA_INVALIDA"));

    mvc.perform(get("/api/admin/denuncias").param("pagina", "101").cookie(cookie(admin)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("PAGINA_INVALIDA"));

    mvc.perform(get("/api/admin/denuncias/{id}", UUID.randomUUID()).cookie(cookie(admin)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("DENUNCIA_INEXISTENTE"));

    mvc.perform(get("/api/admin/denuncias").cookie(cookie(comum)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));
  }

  private void inserirPerfil(ContaDeTeste conta, String apelido) {
    jdbc.sql(
            """
            insert into verificacao_idade (conta_id, metodo, aprovada_em)
            values (:conta, 'ESTIMATIVA_FACIAL', clock_timestamp())
            """)
        .param("conta", conta.id().valor())
        .update();
    jdbc.sql(
            """
            insert into perfil (conta_id, apelido, quer_amizade, quer_namoro, bio, versao,
                criado_em, atualizado_em)
            values (:conta, :apelido, true, false, '', 1, clock_timestamp(), clock_timestamp())
            """)
        .param("conta", conta.id().valor())
        .param("apelido", apelido)
        .update();
  }

  private String entrarNoEncontro(ContaDeTeste a, ContaDeTeste b) throws Exception {
    String id = pares.parear(a, b);
    mvc.perform(get("/api/encontro").cookie(cookie(a))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(b))).andExpect(status().isOk());
    return id;
  }

  private void enviarMensagem(ContaDeTeste conta, String chave, String texto) throws Exception {
    mvc.perform(
            post("/api/encontro/mensagens")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", chave)
                .cookie(cookie(conta))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("texto", texto))))
        .andExpect(status().isCreated());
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

  private UUID denunciar(ContaDeTeste quem, String motivo, String tipo, String ref)
      throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/denuncias")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(quem))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of("motivo", motivo, "contexto", Map.of("tipo", tipo, "id", ref)))))
            .andExpect(status().isCreated())
            .andReturn();
    return UUID.fromString(
        json.readTree(res.getResponse().getContentAsString()).get("id").asString());
  }

  private static Set<String> chaves(JsonNode node) {
    Set<String> nomes = new TreeSet<>();
    node.propertyNames().forEach(nomes::add);
    return nomes;
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
