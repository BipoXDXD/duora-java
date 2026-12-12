package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.moderacao.Auditoria;
import bipotheking.net.duora.moderacao.RegistroDeAuditoria;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.notificacao.infra.EmailNoLog;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class AvisoLegalAdminApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private Auditoria auditoria;
  @Autowired private DespachanteDaOutbox outbox;
  @Autowired private EmailNoLog emailNoLog;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void disparaAvisoParaContasAtivasSemDuplicarEAudita() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    jdbc.sql("update conta set idioma = 'en' where id = :id")
        .param("id", ana.id().valor())
        .update();
    contas.criar(EstadoConta.SUSPENSA, NASCIMENTO);

    mvc.perform(
            post("/api/admin/legal/avisar-mudanca")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enviados").value(2));

    assertThat(outbox.despacharAgora()).isEqualTo(2);
    assertThat(emailNoLog.ultimaPara("chefe@real.example").orElseThrow().assunto())
        .isEqualTo("Os termos e a privacidade do Duora mudaram");
    assertThat(
            emailNoLog
                .ultimaPara(ana.id().valor() + "@teste.duora.invalid")
                .orElseThrow()
                .assunto())
        .isEqualTo("Duora's Terms of Use and Privacy Policy have changed");

    mvc.perform(
            post("/api/admin/legal/avisar-mudanca")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enviados").value(0));

    assertThat(auditoria.pagina(Optional.empty(), 10).itens())
        .extracting(RegistroDeAuditoria::tipo)
        .containsExactly(TipoDeAcao.AVISO_LEGAL_ENVIADO, TipoDeAcao.AVISO_LEGAL_ENVIADO);
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
