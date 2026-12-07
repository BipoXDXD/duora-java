package bipotheking.net.duora.piloto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.ExclusaoDeConta;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.piloto.dominio.RespostaDeFeedback;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class FeedbackApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 2, 10);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private Feedbacks feedbacks;
  @Autowired private ExclusaoDeConta exclusao;
  @Autowired private JsonMapper json;

  @Test
  void cicloCompletoGetPostIdempotenciaEDuplicata() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criarReal("Carol", NASCIMENTO);

    String encontroId = encontroEncerradoPorAcordo(ana, bia);

    // Participante pode enviar
    mvc.perform(get("/api/encontros/" + encontroId + "/feedback").cookie(cookie(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pode").value(true));

    // Terceiro não pode enviar e recebe 404 ao tentar registrar
    mvc.perform(get("/api/encontros/" + encontroId + "/feedback").cookie(cookie(carol)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pode").value(false));

    enviar(carol, encontroId, Map.of("resposta", "SIM"), "chave-terceiro")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("ENCONTRO_INEXISTENTE"));

    // Envio com Idempotency-Key -> 201
    enviar(ana, encontroId, Map.of("resposta", "SIM", "comentario", "Conversa boa!"), "chave-ana-1")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.registrado").value(true));

    // Replay com a mesma chave e mesmo corpo -> 201 idempotente
    enviar(ana, encontroId, Map.of("resposta", "SIM", "comentario", "Conversa boa!"), "chave-ana-1")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.registrado").value(true));

    // Mesma chave com corpo diferente -> 409 CHAVE_DE_IDEMPOTENCIA_REUSADA
    enviar(ana, encontroId, Map.of("resposta", "NAO"), "chave-ana-1")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("CHAVE_DE_IDEMPOTENCIA_REUSADA"));

    // Segunda submissão sem a chave -> 409 FEEDBACK_JA_REGISTRADO
    enviar(ana, encontroId, Map.of("resposta", "TALVEZ"), "chave-ana-2")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("FEEDBACK_JA_REGISTRADO"));

    // Após enviar, GET devolve pode=false
    mvc.perform(get("/api/encontros/" + encontroId + "/feedback").cookie(cookie(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pode").value(false));

    // Bia envia no limite exato de 7 dias sem comentário -> 201
    relogio.avancar(Duration.ofDays(7));
    enviar(bia, encontroId, Map.of("resposta", "TALVEZ"), null)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.registrado").value(true));

    LocalDate diaAna = INICIO.atZone(IntervaloDeDia.FUSO).toLocalDate();
    assertThat(feedbacks.contarPorDia(IntervaloDeDia.de(diaAna), Set.of()))
        .containsEntry(RespostaDeFeedback.SIM, 1L)
        .containsEntry(RespostaDeFeedback.TALVEZ, 0L)
        .containsEntry(RespostaDeFeedback.NAO, 0L);

    // Exclusão da conta apaga feedback_encontro
    exclusao.excluir(ana.id(), true);
    assertThat(
            jdbc.sql("select count(*) from feedback_encontro where conta_id = :c")
                .param("c", ana.id().valor())
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void encontroAbertoOuAposSeteDiasOuComentarioInvalidoSaoRecusados() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criarReal("Bia", NASCIMENTO);

    String abertoId = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());

    // Encontro ainda aberto -> pode=false e POST 404
    mvc.perform(get("/api/encontros/" + abertoId + "/feedback").cookie(cookie(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pode").value(false));
    enviar(ana, abertoId, Map.of("resposta", "NAO"), null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("ENCONTRO_INEXISTENTE"));

    // Encerra encontro
    mvc.perform(
            post("/api/encontro/encerrar")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", "pedir-" + abertoId)
                .cookie(cookie(ana)))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar/resposta")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isNoContent());

    // Comentário inválido (> 500 chars) -> 422 COMENTARIO_INVALIDO
    enviar(ana, abertoId, Map.of("resposta", "NAO", "comentario", "a".repeat(501)), null)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("COMENTARIO_INVALIDO"));

    // 7 dias + 1s após encerramento -> 422 FEEDBACK_FORA_DO_PRAZO e GET pode=false
    relogio.avancar(Duration.ofDays(7).plusSeconds(1));
    mvc.perform(get("/api/encontros/" + abertoId + "/feedback").cookie(cookie(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pode").value(false));
    enviar(ana, abertoId, Map.of("resposta", "NAO"), null)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("FEEDBACK_FORA_DO_PRAZO"));
  }

  @Test
  void semSessaoRecebe401EIdInvalidoRecebe404() throws Exception {
    ContaDeTeste ana = contas.criarReal("Ana", NASCIMENTO);
    mvc.perform(get("/api/encontros/" + UUID.randomUUID() + "/feedback"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));

    enviar(ana, "nao-eh-uuid", Map.of("resposta", "SIM"), null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("ENCONTRO_INEXISTENTE"));
  }

  private ResultActions enviar(
      ContaDeTeste conta, String encontroId, Map<String, Object> corpo, String chave)
      throws Exception {
    var req =
        post("/api/encontros/" + encontroId + "/feedback")
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(corpo));
    if (chave != null) {
      req.header("Idempotency-Key", chave);
    }
    return mvc.perform(req);
  }

  private String encontroEncerradoPorAcordo(ContaDeTeste ana, ContaDeTeste bia) throws Exception {
    String id = pares.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar")
                .header(MesmaOrigem.CABECALHO, "1")
                .header("Idempotency-Key", "pedir-" + id)
                .cookie(cookie(ana)))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/encontro/encerrar/resposta")
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aceito\":true}"))
        .andExpect(status().isNoContent());
    return id;
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
