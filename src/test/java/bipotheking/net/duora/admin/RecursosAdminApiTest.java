package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.moderacao.Banimentos;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.notificacao.infra.EmailNoLog;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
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
class RecursosAdminApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private Banimentos banimentos;
  @Autowired private DespachanteDaOutbox outbox;
  @Autowired private EmailNoLog emailNoLog;
  @Autowired private JsonMapper json;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void pedidoDeRevisaoRespondeNoIdiomaDoPedido() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste alvo = contas.criar("Alvo", NASCIMENTO);
    banimentos.banir(alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id());
    outbox.despacharAgora();
    String corpoEmail =
        emailNoLog.ultimaPara(alvo.id().valor() + "@teste.duora.invalid").orElseThrow().texto();
    String token = corpoEmail.substring(corpoEmail.indexOf("#t=") + 3).strip();

    mvc.perform(
            post("/api/recursos")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(new Cookie("idioma", "en"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", token, "texto", "Please"))))
        .andExpect(status().isAccepted())
        .andExpect(
            jsonPath("$.mensagem")
                .value(
                    "We received your appeal. The review takes up to 48 hours, and we'll reply by"
                        + " email."));
  }

  @Test
  void fluxoPublicoDoRecursoEDecisaoAdminApos24h() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste alvo = contas.criar("Alvo", NASCIMENTO);
    banimentos.banir(alvo.id(), MotivoBanimento.FOTO_SENSIVEL, Optional.empty(), admin.id());
    assertThat(outbox.despacharAgora()).isEqualTo(1);
    String corpoEmail =
        emailNoLog.ultimaPara(alvo.id().valor() + "@teste.duora.invalid").orElseThrow().texto();
    String token = corpoEmail.substring(corpoEmail.indexOf("#t=") + 3).strip();

    mvc.perform(
            post("/api/recursos")
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("token", token, "texto", "Por favor reconsiderem."))))
        .andExpect(status().isAccepted())
        .andExpect(
            jsonPath("$.mensagem")
                .value(
                    "Recebemos seu pedido. A revisão leva até 48 horas e a resposta chega por"
                        + " e-mail."));

    String listaJson =
        mvc.perform(get("/api/admin/recursos").cookie(cookie(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode itens = json.readTree(listaJson);
    assertThat(itens).hasSize(1);
    UUID recursoId = UUID.fromString(itens.get(0).get("id").asString());
    assertThat(itens.get(0).get("apelido").asString()).isEqualTo("Alvo");
    assertThat(itens.get(0).get("regraTexto").asString())
        .isEqualTo("Foto de perfil com conteúdo proibido.");

    mvc.perform(
            post("/api/admin/recursos/{id}/reverter", recursoId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("RECURSO_CEDO_DEMAIS"));

    relogio.avancar(Duration.ofHours(24));
    mvc.perform(
            post("/api/admin/recursos/{id}/reverter", recursoId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nota\":\"Revisado e liberado\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("REVERTIDA"))
        .andExpect(jsonPath("$.contaReativada").value(true));

    assertThat(outbox.despacharAgora()).isEqualTo(1);
    assertThat(
            emailNoLog.ultimaPara(alvo.id().valor() + "@teste.duora.invalid").orElseThrow().texto())
        .contains("Sua conta foi reativada.");

    mvc.perform(
            post("/api/admin/recursos/{id}/manter", recursoId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("RECURSO_JA_DECIDIDO"));
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
