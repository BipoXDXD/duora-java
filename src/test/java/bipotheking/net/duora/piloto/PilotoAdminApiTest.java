package bipotheking.net.duora.piloto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.TreeSet;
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
class PilotoAdminApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1992, 6, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private JsonMapper json;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void contaComumRecebe403ESemSessao401NasTresRotas() throws Exception {
    ContaDeTeste comum = contas.criar("Comum", NASCIMENTO);

    mvc.perform(get("/api/admin/piloto")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/piloto").cookie(cookie(comum)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));

    mvc.perform(
            put("/api/admin/piloto/cadastro")
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aberto\":false}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            put("/api/admin/piloto/cadastro")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(comum))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aberto\":false}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));

    mvc.perform(
            put("/api/admin/piloto/capacidade")
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"maximo\":5}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            put("/api/admin/piloto/capacidade")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(comum))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"maximo\":5}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));
  }

  @Test
  void payloadNuloOuComCampoExtraRecebe400() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");

    for (String invalido :
        new String[] {"{}", "{\"aberto\":null}", "{\"aberto\":true,\"extra\":1}"}) {
      mvc.perform(
              put("/api/admin/piloto/cadastro")
                  .header(MesmaOrigem.CABECALHO, "1")
                  .cookie(cookie(admin))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(invalido))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.codigo").value("CORPO_INVALIDO"));
    }

    for (String invalido : new String[] {"{}", "{\"maximo\":null}", "{\"maximo\":5,\"extra\":1}"}) {
      mvc.perform(
              put("/api/admin/piloto/capacidade")
                  .header(MesmaOrigem.CABECALHO, "1")
                  .cookie(cookie(admin))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(invalido))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.codigo").value("CORPO_INVALIDO"));
    }
  }

  @Test
  void capacidadeForaDaFaixaRecebe422ENaoAudita() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");

    for (int invalido : new int[] {0, 51}) {
      mvc.perform(
              put("/api/admin/piloto/capacidade")
                  .header(MesmaOrigem.CABECALHO, "1")
                  .cookie(cookie(admin))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"maximo\":" + invalido + "}"))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.codigo").value("CAPACIDADE_INVALIDA"));
    }

    assertThat(jdbc.sql("select count(*) from acao_admin").query(Long.class).single()).isZero();
  }

  @Test
  void atualizaCadastroECapacidadeAuditaERetornaGetComChavesExatas() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");

    mvc.perform(
            put("/api/admin/piloto/cadastro")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aberto\":false}"))
        .andExpect(status().isNoContent());

    mvc.perform(
            put("/api/admin/piloto/capacidade")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"maximo\":5}"))
        .andExpect(status().isNoContent());

    String corpo =
        mvc.perform(get("/api/admin/piloto").cookie(cookie(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode raiz = json.readTree(corpo);
    assertThat(chaves(raiz))
        .containsExactlyInAnyOrder(
            "cadastroAberto",
            "maximoSimultaneos",
            "encontrosAtivos",
            "aguardandoVaga",
            "esperaMaisLonga");
    assertThat(raiz.get("cadastroAberto").asBoolean()).isFalse();
    assertThat(raiz.get("maximoSimultaneos").asInt()).isEqualTo(5);
    assertThat(raiz.get("encontrosAtivos").asInt()).isZero();
    assertThat(raiz.get("aguardandoVaga").asInt()).isZero();
    assertThat(raiz.get("esperaMaisLonga").isNull()).isTrue();

    var acoes =
        jdbc.sql("select tipo, alvo_ref from acao_admin order by seq")
            .query((rs, _) -> rs.getString("tipo") + ":" + rs.getString("alvo_ref"))
            .list();
    assertThat(acoes).containsExactly("CADASTRO_ALTERADO:fechado", "CAPACIDADE_ALTERADA:5");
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
