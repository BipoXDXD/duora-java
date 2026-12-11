package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Contas, conexão e pedidos HTTP que os testes da API de voz repetem. */
@Import(EncontrosDeTeste.class)
abstract class VozApiBase extends BancoDeTeste {

  protected static final String SDP_AUDIO =
      "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n";

  @Autowired protected ContasDeTeste contas;
  @Autowired protected EntregaEspia espia;
  @Autowired protected JsonMapper json;

  @BeforeEach
  void esquecerEntregas() {
    espia.esquecer();
  }

  protected ContaDeTeste ana() {
    return contas.criar("Ana", LocalDate.of(1990, 5, 10));
  }

  protected ContaDeTeste bia() {
    return contas.criar("Bia", LocalDate.of(1991, 6, 11));
  }

  protected ResultActions postar(ContaDeTeste conta, String rota, Object corpo) throws Exception {
    return mvc.perform(
        post(rota)
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(corpo)));
  }

  protected ResultActions pedirAbertura(ContaDeTeste conta, String tipo, String id, UUID clienteId)
      throws Exception {
    return postar(
        conta,
        "/api/voz/chamadas",
        Map.of("contexto", Map.of("tipo", tipo, "id", id), "clienteId", clienteId));
  }

  protected JsonNode abrir(
      ContaDeTeste conta, String tipo, String id, UUID clienteId, int statusEsperado)
      throws Exception {
    return json.readTree(
        pedirAbertura(conta, tipo, id, clienteId)
            .andExpect(status().is(statusEsperado))
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  protected UUID conectar(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a.id(), b.id());
    jdbc.sql(
            "insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id, :menor, :maior, :agora)")
        .param("id", id)
        .param("menor", par.menor().valor())
        .param("maior", par.maior().valor())
        .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
    return id;
  }

  protected static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", conta.cookie().substring("duora_sessao=".length()));
  }

  protected static void assertSemContaId(String corpo, ContaDeTeste... contas) {
    for (ContaDeTeste conta : contas) {
      assertThat(corpo).doesNotContain(conta.id().valor().toString());
    }
  }
}
