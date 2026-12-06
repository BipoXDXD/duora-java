package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class DecisoesAdminApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 7, 15);

  @Autowired private ContasDeTeste contas;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void confirmarEDescartarDenunciasViaHttp() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criar("Carol", NASCIMENTO);

    UUID paraConfirmar = inserirDenuncia(ana.id(), bia.id(), MotivoDenuncia.ASSEDIO);
    UUID paraDescartar = inserirDenuncia(ana.id(), carol.id(), MotivoDenuncia.OUTRO);
    UUID contraAdmin = inserirDenuncia(ana.id(), admin.id(), MotivoDenuncia.OUTRO);

    mvc.perform(
            post("/api/admin/denuncias/{id}/confirmar", paraConfirmar)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nota\":\"Ofensa comprovada\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("CONFIRMADA"))
        .andExpect(jsonPath("$.contaBanida").value(true))
        .andExpect(jsonPath("$.contaReativada").value(false));

    assertThat(
            jdbc.sql("select estado from conta where id = :id")
                .param("id", bia.id().valor())
                .query(String.class)
                .single())
        .isEqualTo("BANIDA");

    mvc.perform(
            post("/api/admin/denuncias/{id}/confirmar", paraConfirmar)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("DENUNCIA_JA_RESOLVIDA"));

    mvc.perform(
            post("/api/admin/denuncias/{id}/descartar", paraDescartar)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situacao").value("DESCARTADA"))
        .andExpect(jsonPath("$.contaBanida").value(false));

    mvc.perform(
            post("/api/admin/denuncias/{id}/confirmar", contraAdmin)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));

    mvc.perform(
            post("/api/admin/denuncias/{id}/confirmar", UUID.randomUUID())
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("DENUNCIA_INEXISTENTE"));

    mvc.perform(
            post("/api/admin/denuncias/{id}/descartar", UUID.randomUUID())
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nota\":\"x\\u0000y\"}"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("NOTA_INVALIDA"));
  }

  private UUID inserirDenuncia(ContaId denunciante, ContaId denunciado, MotivoDenuncia motivo) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into denuncia (
                id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                situacao, criada_em
            )
            values (:id, 'PESSOA', :denunciante, :denunciado, :motivo, 'ENCONTRO', :ref,
                'PENDENTE', :agora)
            """)
        .param("id", id)
        .param("denunciante", denunciante.valor())
        .param("denunciado", denunciado.valor())
        .param("motivo", motivo.name())
        .param("ref", UUID.randomUUID().toString())
        .param("agora", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
