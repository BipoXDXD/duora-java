package bipotheking.net.duora.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ConsultaDeAcessoAdministrativo;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.web.BancoDeTeste;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
    properties = {
      "duora.admin.emails=Chefe+filtro@Real.Example",
      "duora.admin.sessao-maxima=PT12H"
    })
class ResumoAdminApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1992, 6, 15);

  @Autowired private ContasDeTeste contas;

  @BeforeEach
  void sincronizarRelogio() {
    relogio.ajustar(jdbc.sql("select clock_timestamp()").query(Instant.class).single());
  }

  @Test
  void exigeSessaoAdministrativaParaLerResumo() throws Exception {
    ContaDeTeste comum = contas.criar("Ana", NASCIMENTO);

    mvc.perform(get("/api/admin/resumo")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/resumo").cookie(cookie(comum)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));
  }

  @Test
  void retornaEstadoAgregadoDaFilaParaAdmin() throws Exception {
    ContaDeTeste admin = contas.criarAdmin("chefe@real.example", "Mod");
    ContaDeTeste ana = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    ContaDeTeste bia = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    Instant agora = relogio.instant();

    jdbc.sql(
            """
            insert into denuncia
              (id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
               situacao, criada_em)
            values
              (:id, 'PESSOA', :denunciante, :denunciado, 'PARECE_MENOR', 'ENCONTRO', :ref,
               'PENDENTE', :em)
            """)
        .param("id", UUID.randomUUID())
        .param("denunciante", ana.id().valor())
        .param("denunciado", bia.id().valor())
        .param("ref", UUID.randomUUID().toString())
        .param("em", OffsetDateTime.ofInstant(agora.minus(Duration.ofHours(13)), ZoneOffset.UTC))
        .update();

    mvc.perform(get("/api/admin/resumo").cookie(cookie(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.p0Pendentes").value(1))
        .andExpect(jsonPath("$.p1Pendentes").value(0))
        .andExpect(jsonPath("$.p2Pendentes").value(0))
        .andExpect(jsonPath("$.fotosPendentes").value(0))
        .andExpect(jsonPath("$.recursosPendentes").value(0))
        .andExpect(jsonPath("$.denunciasPublicasPendentes").value(0))
        .andExpect(jsonPath("$.casosAbertos").value(0))
        .andExpect(jsonPath("$.vencidas").value(1))
        .andExpect(jsonPath("$.maisAntigaPendente").isNotEmpty())
        .andExpect(jsonPath("$.proximoPrazo").isNotEmpty());
  }

  @Test
  void administradoresNormalizaOrdenaEFiltraInvalidosETeste() {
    Administradores admins =
        new Administradores(
            mock(ConsultaDeAcessoAdministrativo.class),
            " , Mod.B@Real.Example , falso@teste.duora.invalid, invalido, mod.a@real.example, mod.b@real.example , ",
            Duration.ofHours(12));

    assertThat(admins.emails()).containsExactly("mod.a@real.example", "mod.b@real.example");
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
