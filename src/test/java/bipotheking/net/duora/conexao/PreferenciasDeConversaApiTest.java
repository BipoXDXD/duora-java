package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

class PreferenciasDeConversaApiTest extends CenarioDeChatDaConexao {

  @Autowired private Conexoes conexoes;
  @Autowired private TransactionTemplate transacao;

  @Test
  void ausenciaDePreferenciaMantemVisivelEAvisosLigados() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);

    listar(ana, false)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].id").value(conexao.toString()))
        .andExpect(jsonPath("$[0].oculta").value(false))
        .andExpect(jsonPath("$[0].avisos").value(true))
        .andExpect(jsonPath("$[0].lembrete").isEmpty());
    listar(ana, true).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    assertThat(contar("preferencia_conversa")).isZero();
  }

  @Test
  void ocultarEMostrarPreservamAvisosDesligados() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());

    avisos(conexao, ana, "{\"ativos\":false}").andExpect(status().isNoContent());
    ocultar(conexao, ana).andExpect(status().isNoContent());

    listar(ana, false).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    listar(ana, true)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].oculta").value(true))
        .andExpect(jsonPath("$[0].avisos").value(false));

    mostrar(conexao, ana).andExpect(status().isNoContent());

    listar(ana, false)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].oculta").value(false))
        .andExpect(jsonPath("$[0].avisos").value(false));
    listar(ana, true).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void outroNaoVeDiferencaNenhuma() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    JsonNode antes = resposta(listar(bia, false));

    ocultar(conexao, ana).andExpect(status().isNoContent());
    avisos(conexao, ana, "{\"ativos\":false}").andExpect(status().isNoContent());

    assertThat(resposta(listar(bia, false))).isEqualTo(antes);
    listar(bia, true).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    assertThat(eventos(bia.id())).isEmpty();
  }

  @Test
  void eventoProprioContemSomenteReferenciaDaConexao() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);

    ocultar(conexao, ana).andExpect(status().isNoContent());
    avisos(conexao, ana, "{\"ativos\":false}").andExpect(status().isNoContent());
    mostrar(conexao, ana).andExpect(status().isNoContent());

    List<JsonNode> eventos = eventos(ana.id());
    assertThat(eventos).hasSize(3);
    for (JsonNode evento : eventos) {
      assertThat(evento.size()).isOne();
      assertThat(evento.get("conexaoId").asString()).isEqualTo(conexao.toString());
    }
    assertThat(eventos(bia.id())).isEmpty();
  }

  @Test
  void mensagemNovaNaoDesocultaENaoEntraNoTotalPrincipal() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    ocultar(conexao, bia).andExpect(status().isNoContent());

    enviarERetornar(conexao, ana, "recebida-oculta", "Olá, Bia");
    JsonNode propria = enviarERetornar(conexao, bia, "propria-oculta", "Olá, Ana");

    listar(bia, false).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    listar(bia, true)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].oculta").value(true))
        .andExpect(jsonPath("$[0].naoLidas").value(1));
    listar(ana, false).andExpect(status().isOk()).andExpect(jsonPath("$[0].naoLidas").value(1));

    mvc.perform(
            post("/api/conexoes/{id}/lidas", conexao)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("ate", propria.get("seq").asLong()))))
        .andExpect(status().isNoContent());

    listar(bia, true)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].oculta").value(true))
        .andExpect(jsonPath("$[0].naoLidas").value(0));
    listar(ana, false).andExpect(status().isOk()).andExpect(jsonPath("$[0].naoLidas").value(1));
    assertThat(
            jdbc.sql("select conta_id from leitura_conexao where conexao_id = :conexao")
                .param("conexao", conexao)
                .query(UUID.class)
                .list())
        .containsExactly(bia.id().valor());
  }

  @Test
  void terceiroEConexaoRevogadaRecusamAsTresMutacoesSemMetadados() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste terceira = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    recusarMutacoes(conexao, terceira);

    assertThat(conexoes.desfazer(conexao, ana.id())).isTrue();
    recusarMutacoes(conexao, bia);
    recusarMutacoes(UUID.randomUUID(), ana);

    assertThat(contar("preferencia_conversa")).isZero();
    assertThat(eventos(ana.id())).isEmpty();
    assertThat(eventos(bia.id())).isEmpty();
    assertThat(eventos(terceira.id())).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"ativos\":null}", "{\"ativos\":[]}", "{"})
  void corpoInvalidoNaoAlteraPreferencias(String corpo) throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());

    avisos(conexao, ana, corpo)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.codigo").value("CORPO_INVALIDO"));

    assertThat(contar("preferencia_conversa")).isZero();
    assertThat(eventos(ana.id())).isEmpty();
  }

  @Test
  void rollbackDaPreferenciaNaoPublicaEventoNemPersisteEstado() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());
    transacao.executeWithoutResult(tx -> {
      try {
        ocultar(conexao, ana).andExpect(status().isNoContent());
        assertThat(contar("preferencia_conversa")).isOne();
      } catch (Exception erro) {
        throw new AssertionError(erro);
      }
      tx.setRollbackOnly();
    });

    assertThat(contar("preferencia_conversa")).isZero();
    assertThat(eventos(ana.id())).isEmpty();
    listar(ana, false).andExpect(status().isOk()).andExpect(jsonPath("$[0].oculta").value(false));
  }

  private void recusarMutacoes(UUID conexao, ContaDeTeste conta) throws Exception {
    for (ResultActions resposta :
        List.of(
            ocultar(conexao, conta),
            mostrar(conexao, conta),
            avisos(conexao, conta, "{\"ativos\":false}"))) {
      resposta
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.codigo").value("CONEXAO_INEXISTENTE"));
    }
  }

  private ResultActions listar(ContaDeTeste conta, boolean ocultas) throws Exception {
    return mvc.perform(
        get("/api/conexoes")
            .queryParam("ocultas", Boolean.toString(ocultas))
            .cookie(cookie(conta)));
  }

  private ResultActions ocultar(UUID conexao, ContaDeTeste conta) throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/ocultar", conexao)
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta)));
  }

  private ResultActions mostrar(UUID conexao, ContaDeTeste conta) throws Exception {
    return mvc.perform(
        delete("/api/conexoes/{id}/ocultar", conexao)
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta)));
  }

  private ResultActions avisos(UUID conexao, ContaDeTeste conta, String corpo) throws Exception {
    return mvc.perform(
        put("/api/conexoes/{id}/avisos", conexao)
            .header(MesmaOrigem.CABECALHO, "1")
            .cookie(cookie(conta))
            .contentType(MediaType.APPLICATION_JSON)
            .content(corpo));
  }

  private JsonNode resposta(ResultActions resposta) throws Exception {
    return json.readTree(
        resposta.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  }

  private List<JsonNode> eventos(ContaId conta) {
    return jdbc
        .sql(
            "select dados::text from evento_conta where nome = 'conexao.preferencias' and conta_id = :conta order by seq")
        .param("conta", conta.valor())
        .query(String.class)
        .list()
        .stream()
        .map(json::readTree)
        .toList();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", conta.cookie().substring("duora_sessao=".length()));
  }
}
