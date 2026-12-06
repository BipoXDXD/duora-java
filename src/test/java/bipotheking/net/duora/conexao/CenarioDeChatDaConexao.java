package bipotheking.net.duora.conexao;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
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

@Import(EntregaEspia.class)
abstract class CenarioDeChatDaConexao extends BancoDeTeste {

  @Autowired protected ContasDeTeste contas;
  @Autowired protected JsonMapper json;
  @Autowired protected EntregaEspia espia;

  @BeforeEach
  void esquecerEventos() {
    espia.esquecer();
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

  protected ResultActions enviar(UUID conexao, ContaDeTeste conta, String chave, String texto)
      throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/mensagens", conexao)
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", chave)
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("texto", texto))));
  }

  protected JsonNode enviarERetornar(UUID conexao, ContaDeTeste conta, String chave, String texto)
      throws Exception {
    return json.readTree(
        enviar(conexao, conta, chave, texto)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  protected ResultActions resolver(UUID conexao, String mensagem, ContaDeTeste conta)
      throws Exception {
    return mvc.perform(
        get("/api/conexoes/{id}/mensagens/{mensagem}", conexao, mensagem).cookie(cookie(conta)));
  }

  protected long contar(String tabela) {
    return jdbc.sql("select count(*) from " + tabela).query(Long.class).single();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", conta.cookie().substring("duora_sessao=".length()));
  }
}
