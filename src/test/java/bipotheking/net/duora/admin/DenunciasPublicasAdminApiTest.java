package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.DenunciasPublicas;
import bipotheking.net.duora.moderacao.Auditoria;
import bipotheking.net.duora.moderacao.RegistroDeAuditoria;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class DenunciasPublicasAdminApiTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private DenunciasPublicas denunciasPublicas;
  @Autowired private Auditoria auditoria;
  @Autowired private JsonMapper json;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void abusoInfantilPublicaEntraComoP0EResolverAudita() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    denunciasPublicas.registrar(
        "ABUSO_INFANTIL",
        "Conteúdo suspeito encontrado",
        "https://meetduora.com/exemplo",
        "pessoa@real.example",
        "tok",
        "127.0.0.1",
        Idioma.PT);

    String corpo =
        mvc.perform(get("/api/admin/denuncias-publicas").cookie(cookie(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode lista = json.readTree(corpo);
    assertThat(lista).hasSize(1);
    JsonNode item = lista.get(0);
    assertThat(item.get("motivo").asString()).isEqualTo("ABUSO_INFANTIL");
    assertThat(item.get("severidade").asString()).isEqualTo("P0");
    UUID id = UUID.fromString(item.get("id").asString());

    mvc.perform(
            post("/api/admin/denuncias-publicas/{id}/resolver", id)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nota\":\"Tratada\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("RESOLVIDA"));

    assertThat(auditoria.pagina(Optional.empty(), 10).itens())
        .extracting(RegistroDeAuditoria::tipo)
        .containsExactly(TipoDeAcao.DENUNCIA_PUBLICA_RESOLVIDA);

    mvc.perform(
            post("/api/admin/denuncias-publicas/{id}/resolver", id)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("DENUNCIA_PUBLICA_JA_RESOLVIDA"));

    mvc.perform(
            post("/api/admin/denuncias-publicas/{id}/resolver", UUID.randomUUID())
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("DENUNCIA_PUBLICA_INEXISTENTE"));
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
