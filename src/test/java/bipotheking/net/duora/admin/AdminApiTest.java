package bipotheking.net.duora.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class AdminApiTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void adminRecebeEu() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");

    mvc.perform(get("/api/admin/eu").cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.admin").value(true));
  }

  @Test
  void contaComumETesteRecebemAcessoNegado() throws Exception {
    ContaDeTeste comum = contas.criar("Ana", LocalDate.of(1992, 3, 4));
    ContaDeTeste suspensa =
        contas.criarComEmail(EstadoConta.SUSPENSA, "chefe@real.example", LocalDate.of(1990, 1, 1));

    mvc.perform(get("/api/admin/eu")).andExpect(status().isUnauthorized());

    mvc.perform(get("/api/admin/eu").cookie(cookie(comum)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));

    mvc.perform(get("/api/admin/eu").cookie(cookie(suspensa)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"));
  }

  @Test
  void sessaoDeAdminCom12hPedeReautenticacao() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");

    jdbc.sql(
            "update sessao set criada_em = clock_timestamp() - interval '11 hours 59 minutes' where conta_id = :id")
        .param("id", admin.id().valor())
        .update();
    mvc.perform(get("/api/admin/eu").cookie(cookie(admin))).andExpect(status().isOk());

    jdbc.sql(
            "update sessao set criada_em = clock_timestamp() - interval '12 hours 1 second' where conta_id = :id")
        .param("id", admin.id().valor())
        .update();
    mvc.perform(get("/api/admin/eu").cookie(cookie(admin)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("REAUTENTICACAO_NECESSARIA"));
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
