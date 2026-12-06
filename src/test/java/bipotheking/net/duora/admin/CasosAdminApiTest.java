package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.moderacao.Auditoria;
import bipotheking.net.duora.moderacao.RegistroDeAuditoria;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.ImagemProcessada;
import bipotheking.net.duora.web.MesmaOrigem;
import bipotheking.net.duora.web.ProcessadorDeImagem;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.json.JsonMapper;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class CasosAdminApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private ProcessadorDeImagem processador;
  @Autowired private Auditoria auditoria;
  @Autowired private JsonMapper json;

  private final List<UUID> imagens = new ArrayList<>();

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @AfterEach
  void limparImagens() {
    for (UUID id : imagens) {
      armazem.apagar("encontro", id);
      armazem.apagar("abuso", id);
    }
    imagens.clear();
  }

  @Test
  void abrirVerImagemAuditarCadaLeituraExigirProtocoloEApagarMaterial() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste suspeita = contas.criar("Suspeita", NASCIMENTO);
    UUID encontroId = UUID.randomUUID();
    UUID imagemId = UUID.randomUUID();
    imagens.add(imagemId);

    jdbc.sql(
            "insert into encontro (id, origem, cenario_id, versao, estado, aberto_em, encerrado_em, motivo)"
                + " values (:id, 'PUBLICO', 'terraco', 0, '{}'::jsonb, :em, :em, 'SAIU')")
        .param("id", encontroId)
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into imagem_encontro (id, encontro_id, autor, largura, altura, criada_em)
            values (:id, :encontro, :autor, 800, 1200, :em)
            """)
        .param("id", imagemId)
        .param("encontro", encontroId)
        .param("autor", suspeita.id().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    try (ImagemProcessada proc =
        processador.processar(
            new ByteArrayInputStream(FotosDeTeste.fixture(FotosDeTeste.RETRATO)))) {
      armazem.guardar("encontro", imagemId, proc);
    }

    String abertura =
        mvc.perform(
                post("/api/admin/casos")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(admin))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "imagemId",
                                imagemId.toString(),
                                "origem",
                                "ADMIN",
                                "contaSuspeita",
                                suspeita.id().valor().toString()))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.situacao").value("ABERTO"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID casoId = UUID.fromString(json.readTree(abertura).get("id").asString());

    assertThat(armazem.ler("encontro", imagemId, Variante.NITIDA)).isEmpty();
    assertThat(armazem.ler("abuso", imagemId, Variante.NITIDA)).isPresent();
    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", suspeita.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("SUSPENSA");

    mvc.perform(get("/api/admin/casos").cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(casoId.toString()));

    mvc.perform(get("/api/admin/casos/{id}", casoId).cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.contaSuspeitaApelido").value("Suspeita"))
        .andExpect(jsonPath("$.materialDisponivel").value(true));

    mvc.perform(get("/api/admin/casos/{id}/pacote", casoId).cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sha256Nitida").isString())
        .andExpect(jsonPath("$.materialDisponivel").value(true));

    mvc.perform(get("/api/admin/casos/{id}/imagem", casoId).cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/webp"))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, no-store"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"));

    mvc.perform(get("/api/admin/casos/{id}/imagem", casoId).cookie(cookie(admin)))
        .andExpect(status().isOk());

    mvc.perform(
            post("/api/admin/casos/{id}/apagar-material", casoId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("PROTOCOLO_OBRIGATORIO"));

    mvc.perform(
            post("/api/admin/casos/{id}/reporte", casoId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"protocolo\":\"   \"}"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("PROTOCOLO_INVALIDO"));

    mvc.perform(
            post("/api/admin/casos/{id}/reporte", casoId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"protocolo\":\"PF-2026-12345\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("REPORTADO"));

    mvc.perform(
            post("/api/admin/casos/{id}/apagar-material", casoId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("APAGADO"));

    assertThat(armazem.ler("abuso", imagemId, Variante.NITIDA)).isEmpty();
    mvc.perform(get("/api/admin/casos/{id}/imagem", casoId).cookie(cookie(admin)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("MATERIAL_INDISPONIVEL"));

    assertThat(auditoria.pagina(Optional.empty(), 10).itens())
        .extracting(RegistroDeAuditoria::tipo)
        .containsExactly(
            TipoDeAcao.MATERIAL_APAGADO,
            TipoDeAcao.REPORTE_REGISTRADO,
            TipoDeAcao.MATERIAL_VISTO,
            TipoDeAcao.MATERIAL_VISTO,
            TipoDeAcao.CASO_ABERTO);
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
