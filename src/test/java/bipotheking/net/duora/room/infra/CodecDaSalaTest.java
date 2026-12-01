package bipotheking.net.duora.room.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;

/** Uma carga corrompida jamais vira um jogo parcial nem revela sua representação persistida. */
@ExtendWith(OutputCaptureExtension.class)
class CodecDaSalaTest extends BancoDeTeste {

  private static final String APELIDO = "NomeReservadoDoCodec";

  @ParameterizedTest
  @ValueSource(strings = {"versao", "cenario", "peca", "lugar", "projecao"})
  void snapshotDesconhecidoOuInconsistenteFalhaSemCarga(String defeito, CapturedOutput logs)
      throws Exception {
    Cookie assento = criar();
    switch (defeito) {
      case "versao" -> jdbc.sql("update sala_compartilhada set versao_snapshot = 99").update();
      case "cenario" ->
          jdbc.sql("update sala_compartilhada set cenario_id = 'desconhecido'").update();
      case "peca" ->
          jdbc.sql(
                  """
                  update sala_compartilhada set snapshot = jsonb_set(snapshot,
                      '{estado,composicao}', '{"peca-inexistente":"C1"}'::jsonb)
                  """)
              .update();
      case "lugar" ->
          jdbc.sql(
                  """
                  update sala_compartilhada set snapshot = jsonb_set(snapshot,
                      '{estado,composicao}', '{"telescopio":"lugar-inexistente"}'::jsonb)
                  """)
              .update();
      case "projecao" ->
          jdbc.sql(
                  """
                  update sala_compartilhada set snapshot = jsonb_set(snapshot,
                      '{participantes,A,resumoToken}', to_jsonb(repeat('f', 64)))
                  """)
              .update();
      default -> throw new AssertionError(defeito);
    }

    mvc.perform(get("/api/sala").cookie(assento))
        .andExpect(status().isInternalServerError())
        .andExpect(content().string(not(containsString(APELIDO))))
        .andExpect(content().string(not(containsString("composicao"))));
    assertThat(logs.getAll()).doesNotContain(APELIDO, "peca-inexistente", "lugar-inexistente");
    assertThat(
            jdbc.sql("select versao_snapshot from sala_compartilhada")
                .query(Integer.class)
                .single())
        .isEqualTo("versao".equals(defeito) ? 99 : 1);
  }

  @Test
  void encerramentoRedigeSnapshotSemInventarParticipantes() throws Exception {
    Cookie assento = criar();
    mvc.perform(post("/api/sala/sair").cookie(assento).header(MesmaOrigem.CABECALHO, "1"))
        .andExpect(status().isNoContent());

    assertThat(
            jdbc.sql(
                    """
                    select count(*) from sala_compartilhada
                    where snapshot is null and convite_valor is null and encerrada_em is not null
                    """)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    assertThat(jdbc.sql("select count(*) from sala_convite").query(Integer.class).single())
        .isZero();
    assertThat(jdbc.sql("select count(*) from sala_conta_ativa").query(Integer.class).single())
        .isZero();
    mvc.perform(get("/api/sala").cookie(assento)).andExpect(status().isGone());
  }

  private Cookie criar() throws Exception {
    String cookie =
        mvc.perform(
                post("/api/salas")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"apelido\":\"" + APELIDO + "\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getHeader("Set-Cookie");
    assertThat(cookie).isNotNull();
    String token = cookie.split(";", 2)[0].split("=", 2)[1];
    assertThat(cookie.toLowerCase(Locale.ROOT)).contains("httponly");
    return new Cookie("duora_assento", token);
  }
}
