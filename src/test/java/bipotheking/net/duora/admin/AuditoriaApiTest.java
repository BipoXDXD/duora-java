package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.moderacao.Auditoria;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class AuditoriaApiTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private Auditoria auditoria;
  @Autowired private PlatformTransactionManager gerenciador;
  @Autowired private JsonMapper json;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void chavesDoJsonExatamenteAsDoRecord() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste alvo = contas.criar("Alvo", LocalDate.of(1994, 4, 4));

    new TransactionTemplate(gerenciador)
        .executeWithoutResult(_ ->
            auditoria.registrar(
                admin.id(),
                TipoDeAcao.DENUNCIA_CONFIRMADA,
                Optional.of(alvo.id()),
                Optional.of("ref-123"),
                Nota.de("Motivo interno")));

    String corpo =
        mvc.perform(get("/api/admin/auditoria").cookie(cookie(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode raiz = json.readTree(corpo);
    assertThat(chaves(raiz)).containsExactlyInAnyOrder("itens", "proximaAntesDe");
    assertThat(raiz.get("itens")).hasSize(1);
    JsonNode item = raiz.get("itens").get(0);
    assertThat(chaves(item))
        .containsExactlyInAnyOrder(
            "seq", "adminApelido", "tipo", "alvoApelido", "referencia", "nota", "criadaEm");
    assertThat(item.get("adminApelido").asString()).isEqualTo("Mod");
    assertThat(item.get("tipo").asString()).isEqualTo("DENUNCIA_CONFIRMADA");
    assertThat(item.get("alvoApelido").asString()).isEqualTo("Alvo");
    assertThat(item.get("referencia").asString()).isEqualTo("ref-123");
    assertThat(item.get("nota").asString()).isEqualTo("Motivo interno");
  }

  @Test
  void contaComumRecebe403ESemSessao401() throws Exception {
    ContaDeTeste comum = contas.criar("Ana", LocalDate.of(1992, 3, 4));

    mvc.perform(get("/api/admin/auditoria")).andExpect(status().isUnauthorized());

    mvc.perform(get("/api/admin/auditoria").cookie(cookie(comum)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));
  }

  @Test
  void antesDeNaoPositivoRecebe400() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");

    mvc.perform(get("/api/admin/auditoria").param("antesDe", "0").cookie(cookie(admin)))
        .andExpect(status().isBadRequest());

    mvc.perform(get("/api/admin/auditoria").param("antesDe", "-5").cookie(cookie(admin)))
        .andExpect(status().isBadRequest());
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
