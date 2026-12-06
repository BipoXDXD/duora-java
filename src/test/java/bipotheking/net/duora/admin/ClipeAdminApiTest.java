package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ConsultaDeAcessoAdministrativo;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.ExigenciaAdicionalDeSessao;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.json.JsonMapper;

@TestPropertySource(
    properties = {
      "duora.admin.emails=AdMiN.rEaL+tag@gmail.com,ana@teste.duora.invalid",
      "duora.admin.sessao-maxima=PT12H"
    })
class ClipeAdminApiTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private Sessoes sessoes;
  @Autowired private GeradorDeIds ids;
  @Autowired private ConsultaDeAcessoAdministrativo consultaAdmin;
  @Autowired private Administradores administradores;
  @Autowired private List<ExigenciaAdicionalDeSessao> exigencias;
  @Autowired private JsonMapper json;

  @BeforeEach
  void sincronizarRelogioComPostgres() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void contaDeTesteNuncaViraAdminMesmoNaAllowlist() throws Exception {
    ContaDeTeste ana = criarContaComEmail(EstadoConta.ATIVA, "ana@teste.duora.invalid");
    ContaDeTeste bia = contas.criarAtiva();
    UUID denuncia = criarDenunciaComClipe(ana, bia);

    assertThat(consultaAdmin.emailPermitido(ana.id(), Set.of("ana@teste.duora.invalid"))).isFalse();
    assertThat(administradores.eAdmin(ana.id())).isFalse();

    mvc.perform(get("/api/admin/denuncias/{id}/clipe", denuncia).cookie(cookie(ana)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"))
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("RIFF"))));
  }

  @Test
  void adminNormalizadoComSessaoMenorQue12hBaixaWavComCabecalhosRestritos() throws Exception {
    // Allowlist tem "AdMiN.rEaL+tag@gmail.com"; conta tem "admin.real+outro@googlemail.com".
    ContaDeTeste admin = criarContaComEmail(EstadoConta.ATIVA, "admin.real+outro@googlemail.com");
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID denuncia = criarDenunciaComClipe(ana, bia);
    byte[] wavEsperado = wavValido(1_500);

    // Sessão com 11h59m55s (menor que 12h no PostgreSQL) -> 200 audio/wav.
    jdbc.sql(
            "update sessao set criada_em = clock_timestamp() - interval '11 hours 59 minutes 55 seconds' where conta_id = :id")
        .param("id", admin.id().valor())
        .update();

    mvc.perform(get("/api/admin/denuncias/{id}/clipe", denuncia).cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "audio/wav"))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(
            header()
                .string(
                    HttpHeaders.CONTENT_DISPOSITION,
                    org.hamcrest.Matchers.startsWith("attachment;")))
        .andExpect(content().bytes(wavEsperado));

    // Inexistente para admin válido -> 404.
    mvc.perform(get("/api/admin/denuncias/{id}/clipe", UUID.randomUUID()).cookie(cookie(admin)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CLIPE_INEXISTENTE"));

    // Sessão com 12h exatas no PG -> 403 REAUTENTICACAO_NECESSARIA.
    jdbc.sql(
            "update sessao set criada_em = clock_timestamp() - interval '12 hours' where conta_id = :id")
        .param("id", admin.id().valor())
        .update();
    mvc.perform(get("/api/admin/denuncias/{id}/clipe", denuncia).cookie(cookie(admin)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("REAUTENTICACAO_NECESSARIA"));
  }

  @Test
  void semSessaoContaComumInativaListaVaziaERotaInexistente() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste comumReal = criarContaComEmail(EstadoConta.ATIVA, "comum@real.duora.invalid");
    ContaDeTeste suspensaNaLista = criarContaComEmail(EstadoConta.SUSPENSA, "adminreal@gmail.com");
    UUID denuncia = criarDenunciaComClipe(ana, bia);

    // Sem sessão -> 401.
    mvc.perform(get("/api/admin/denuncias/{id}/clipe", denuncia))
        .andExpect(status().isUnauthorized());

    // Conta comum real fora da allowlist -> 403.
    assertThat(administradores.eAdmin(comumReal.id())).isFalse();
    mvc.perform(get("/api/admin/denuncias/{id}/clipe", denuncia).cookie(cookie(comumReal)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));

    // Conta na allowlist mas inativa -> 403.
    assertThat(administradores.eAdmin(suspensaNaLista.id())).isFalse();
    mvc.perform(get("/api/admin/denuncias/{id}/clipe", denuncia).cookie(cookie(suspensaNaLista)))
        .andExpect(status().isForbidden());

    // Rota administrativa inexistente protegida para não-admin (403, não 404).
    mvc.perform(get("/api/admin/inexistente").cookie(cookie(comumReal)))
        .andExpect(status().isForbidden());

    // Lista vazia nega todos e configuração > PT12H falha no construtor.
    Administradores semAllowlist = new Administradores(consultaAdmin, "", Duration.ofHours(12));
    ContaDeTeste admin = criarContaComEmail(EstadoConta.ATIVA, "admin.real@gmail.com");
    assertThat(semAllowlist.eAdmin(admin.id())).isFalse();
    assertThatThrownBy(
            () -> new Administradores(consultaAdmin, "admin.real@gmail.com", Duration.ofHours(13)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void exigeAdminRegistradoNoPrefixoEAusenciaDeProviderFalhaFechadaPreservandoAsync()
      throws Exception {
    // Contexto real tem ExigeAdmin cobrindo /api/admin/**.
    assertThat(exigencias)
        .anySatisfy(e -> assertThat(e.padroesProtegidos()).contains("/api/admin/**"));

    var exigeSemAdmin =
        org.springframework.beans.BeanUtils.instantiateClass(
            Class.forName("bipotheking.net.duora.conta.web.ExigeSessao")
                .getDeclaredConstructor(
                    Class.forName("bipotheking.net.duora.conta.web.SessaoDaRequisicao"),
                    bipotheking.net.duora.conta.ContaIndisponivel.class,
                    List.class),
            null,
            bipotheking.net.duora.conta.ContaIndisponivel.semMotivoEspecifico(),
            List.of());

    // Dispatch ASYNC continua passando direto sem revalidar sessão.
    MockHttpServletRequest reqAsync = new MockHttpServletRequest("GET", "/api/admin/qualquer");
    reqAsync.setDispatcherType(DispatcherType.ASYNC);
    org.springframework.web.util.ServletRequestPathUtils.parseAndCache(reqAsync);
    var preHandle =
        exigeSemAdmin
            .getClass()
            .getDeclaredMethod(
                "preHandle",
                jakarta.servlet.http.HttpServletRequest.class,
                jakarta.servlet.http.HttpServletResponse.class,
                Object.class);
    preHandle.setAccessible(true);
    assertThat(
            preHandle.invoke(exigeSemAdmin, reqAsync, new MockHttpServletResponse(), new Object()))
        .isEqualTo(true);

    // Simular ausência do provider de /api/admin/** no ExigeSessao: falha fechada (nunca libera).
    MockHttpServletRequest reqAdmin = new MockHttpServletRequest("GET", "/api/admin/qualquer");
    reqAdmin.setDispatcherType(DispatcherType.REQUEST);
    org.springframework.web.util.ServletRequestPathUtils.parseAndCache(reqAdmin);
    assertThatThrownBy(() ->
            preHandle.invoke(exigeSemAdmin, reqAdmin, new MockHttpServletResponse(), new Object()))
        .hasCauseInstanceOf(ErroDeNegocio.class);
  }

  private ContaDeTeste criarContaComEmail(EstadoConta estado, String email) {
    UUID id = ids.novo();
    var agora = relogio.instant().atOffset(ZoneOffset.UTC);
    jdbc.sql(
            """
            insert into conta (id, email, estado, data_nascimento, criada_em, ativada_em)
            values (:id, :email, :estado, :nasc, :agora, :agora)
            """)
        .param("id", id)
        .param("email", email)
        .param("estado", estado.name())
        .param("nasc", LocalDate.of(1990, 5, 10))
        .param("agora", agora)
        .update();
    ContaId contaId = new ContaId(id);
    return new ContaDeTeste(contaId, "duora_sessao=" + sessoes.abrir(contaId, OrigemDeTeste.LOCAL));
  }

  private UUID criarDenunciaComClipe(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    UUID conexao = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(ana.id(), bia.id());
    jdbc.sql("insert into conexao (id,conta_menor,conta_maior,criada_em) values (:id,:a,:b,:em)")
        .param("id", conexao)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    String resp =
        mvc.perform(
                post("/api/denuncias")
                    .cookie(cookie(ana))
                    .header(MesmaOrigem.CABECALHO, "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "motivo",
                                "ASSEDIO",
                                "contexto",
                                Map.of("tipo", "CONEXAO", "id", conexao.toString())))))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID denuncia = UUID.fromString(json.readTree(resp).get("id").asString());
    mvc.perform(
            multipart("/api/denuncias/{id}/clipe", denuncia)
                .file(new MockMultipartFile("audio", "clipe.wav", "audio/wav", wavValido(1_500)))
                .param("consentimento", "true")
                .cookie(cookie(ana))
                .header(MesmaOrigem.CABECALHO, "1"))
        .andExpect(status().isCreated());
    return denuncia;
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }

  private static byte[] wavValido(int duracaoMs) {
    int amostras = (16_000 * duracaoMs) / 1000;
    int dataSize = amostras * 2;
    ByteArrayOutputStream out = new ByteArrayOutputStream(44 + dataSize);
    out.writeBytes("RIFF".getBytes(StandardCharsets.US_ASCII));
    out.writeBytes(leInt(36 + dataSize));
    out.writeBytes("WAVE".getBytes(StandardCharsets.US_ASCII));
    out.writeBytes("fmt ".getBytes(StandardCharsets.US_ASCII));
    out.writeBytes(leInt(16));
    out.writeBytes(leShort(1));
    out.writeBytes(leShort(1));
    out.writeBytes(leInt(16_000));
    out.writeBytes(leInt(32_000));
    out.writeBytes(leShort(2));
    out.writeBytes(leShort(16));
    out.writeBytes("data".getBytes(StandardCharsets.US_ASCII));
    out.writeBytes(leInt(dataSize));
    out.writeBytes(new byte[dataSize]);
    return out.toByteArray();
  }

  private static byte[] leInt(int v) {
    return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array();
  }

  private static byte[] leShort(int v) {
    return ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((short) v).array();
  }
}
