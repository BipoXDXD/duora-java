package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class FotosAdminApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private FotosDeTeste fotosDeTeste;
  @Autowired private JsonMapper json;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void listaFotoNitidaEAprovaRecusaOuBane() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criar("Carol", NASCIMENTO);
    FotoId fotoA = fotosDeTeste.enviar(ana.id());
    FotoId fotoB = fotosDeTeste.enviar(bia.id());
    FotoId fotoC = fotosDeTeste.enviar(carol.id());

    String corpo =
        mvc.perform(get("/api/admin/fotos").cookie(cookie(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode lista = json.readTree(corpo);
    assertThat(lista).hasSize(3);
    assertThat(lista.get(0).get("id").asString()).isEqualTo(fotoA.valor().toString());
    assertThat(lista.get(0).get("apelido").asString()).isEqualTo("Ana");

    mvc.perform(get("/api/admin/fotos/{id}/nitida", fotoA.valor()).cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/webp"))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, no-store"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline"));

    mvc.perform(
            post("/api/admin/fotos/{id}/aprovar", fotoA.valor())
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("APROVADA"))
        .andExpect(jsonPath("$.contaBanida").value(false));

    mvc.perform(
            post("/api/admin/fotos/{id}/recusar", fotoB.valor())
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nota\":\"Sem rosto\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("RECUSADA"))
        .andExpect(jsonPath("$.contaBanida").value(false));

    mvc.perform(
            post("/api/admin/fotos/{id}/recusar-e-banir", fotoC.valor())
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nota\":\"Conteúdo proibido\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("RECUSADA"))
        .andExpect(jsonPath("$.contaBanida").value(true));

    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", carol.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("BANIDA");

    mvc.perform(get("/api/admin/fotos").param("pagina", "-1").cookie(cookie(admin)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("PAGINA_INVALIDA"));

    mvc.perform(get("/api/admin/fotos/{id}/nitida", UUID.randomUUID()).cookie(cookie(admin)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("IMAGEM_INEXISTENTE"));
  }

  @Test
  void paginacaoRealEntregaPaginaZeroEPaginaUmEmOrdemDeterministica() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    Instant base = relogio.instant();
    List<UUID> idsEsperados = new ArrayList<>();
    for (int i = 0; i < 55; i++) {
      ContaDeTeste dona = contas.criar("Pessoa" + i, NASCIMENTO);
      UUID fotoId = UUID.randomUUID();
      idsEsperados.add(fotoId);
      jdbc.sql(
              """
              insert into foto (id, conta_id, estado, largura, altura, enviada_em, decidida_em)
              values (:id, :conta, 'PENDENTE', 600, 600, :enviadaEm, null)
              """)
          .param("id", fotoId)
          .param("conta", dona.id().valor())
          .param("enviadaEm", base.plusSeconds(i).atOffset(ZoneOffset.UTC))
          .update();
    }

    String pagina0Json =
        mvc.perform(get("/api/admin/fotos").param("pagina", "0").cookie(cookie(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String pagina1Json =
        mvc.perform(get("/api/admin/fotos").param("pagina", "1").cookie(cookie(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode pagina0 = json.readTree(pagina0Json);
    JsonNode pagina1 = json.readTree(pagina1Json);

    assertThat(pagina0).hasSize(50);
    assertThat(pagina1).hasSize(5);
    List<UUID> recebidos0 = new ArrayList<>();
    pagina0.forEach(item -> recebidos0.add(UUID.fromString(item.get("id").asString())));
    List<UUID> recebidos1 = new ArrayList<>();
    pagina1.forEach(item -> recebidos1.add(UUID.fromString(item.get("id").asString())));

    assertThat(recebidos0).containsExactlyElementsOf(idsEsperados.subList(0, 50));
    assertThat(recebidos1).containsExactlyElementsOf(idsEsperados.subList(50, 55));
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
