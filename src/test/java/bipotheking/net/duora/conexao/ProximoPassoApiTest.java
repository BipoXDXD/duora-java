package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.dominio.RepositorioDeMensagensDaConexao;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.CenarioMinimo;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.sala.EncontrosPrivados;
import bipotheking.net.duora.sala.HistoricoDeCenarios;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

class ProximoPassoApiTest extends CenarioDeChatDaConexao {

  @Autowired private HistoricoDeCenarios historico;
  @Autowired private EncontrosPrivados privados;
  @Autowired private Conexoes conexoes;
  @Autowired private Sessoes sessoes;
  @Autowired private ConviteNaConversa convites;
  @Autowired private RepositorioDeMensagensDaConexao mensagens;
  @Autowired private TransactionTemplate transacao;
  @MockitoSpyBean private CatalogoDeCenarios catalogo;

  @Test
  void proximoPassoMostraLembreteRealAposVinteEQuatroHoras() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    relogio.avancar(Duration.ofHours(24));
    proximo(conexao, ana)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lembrete").value("PRIMEIRA_MENSAGEM"));
    enviarERetornar(conexao, ana, "lembrete-primeira-0001", "Oi");
    proximo(conexao, ana).andExpect(status().isOk()).andExpect(jsonPath("$.lembrete").isEmpty());
    relogio.avancar(Duration.ofHours(48));
    proximo(conexao, bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lembrete").value("SUA_VEZ"));
  }

  @Test
  void sugereCenarioQueNenhumJogou() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    doReturn(
            List.of(
                Terraco.CENARIO,
                CenarioMinimo.CENARIO,
                CenarioMinimo.COM_ABERTURA,
                CenarioMinimo.COM_ABERTURA_INSTANTANEA))
        .when(catalogo)
        .sorteaveis();
    historico.registrar(ana.id(), Terraco.ID);
    historico.registrar(bia.id(), CenarioMinimo.CENARIO.id());

    proximo(conexao, ana)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.cenarioSugerido").value(CenarioMinimo.COM_ABERTURA.id()))
        .andExpect(jsonPath("$.lembrete").isEmpty());
    proximo(conexao, bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.cenarioSugerido").value(CenarioMinimo.COM_ABERTURA.id()));
  }

  @Test
  void semCenarioNovoSugereNull() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    doReturn(List.of(Terraco.CENARIO, CenarioMinimo.CENARIO)).when(catalogo).sorteaveis();
    historico.registrar(ana.id(), Terraco.ID);
    historico.registrar(bia.id(), CenarioMinimo.CENARIO.id());

    assertThat(ler(proximo(conexao, ana).andExpect(status().isOk())))
        .isEqualTo(json.readTree("{\"cenarioSugerido\":null,\"lembrete\":null}"));
  }

  @Test
  void sugestaoExigeConexaoAtual() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    proximo(conexao, ana).andExpect(status().isOk());
    proximo(conexao, pronta("Eva")).andExpect(status().isNotFound());
    assertThat(conexoes.desfazer(conexao, bia.id())).isTrue();
    proximo(conexao, ana).andExpect(status().isNotFound());
  }

  @Test
  void conviteTemSomenteReferenciaNaMensagemNoMarcadorENoEvento() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    JsonNode convite = convidar(conexao, ana, "e2-criar-0001");
    assertThat(convite.propertyNames())
        .containsExactlyInAnyOrder(
            "id", "seq", "minha", "tipo", "segmentos", "encontroId", "criadaEm");
    assertThat(convite.get("tipo").asString()).isEqualTo("CONVITE");
    assertThat(convite.get("segmentos").isEmpty()).isTrue();
    assertThat(convite.get("minha").asBoolean()).isTrue();
    assertThat(convidar(conexao, ana, "e2-criar-0001")).isEqualTo(convite);
    assertThat(contar("encontro")).isOne();
    assertThat(contar("mensagem_conexao")).isOne();
    assertThat(
            jdbc.sql("select count(*) from outbox where tipo = 'aviso-de-conversa'")
                .query(Long.class)
                .single())
        .isOne();
    assertThat(
            jdbc.sql("select carga::text from outbox where tipo = 'aviso-de-conversa'")
                .query(String.class)
                .single())
        .contains("intencaoId")
        .doesNotContain("cenario", "token", "texto");
    assertThat(
            jdbc.sql("select sum(usados) from uso_conta_nova where tipo='CONVITE'")
                .query(Long.class)
                .single())
        .isOne();
    JsonNode marcador =
        json.readTree(
            jdbc.sql("select resposta::text from chave_de_idempotencia where chave='e2-criar-0001'")
                .query(String.class)
                .single());
    assertThat(marcador.propertyNames()).containsExactlyInAnyOrder("conexaoId", "mensagemId");
    for (String corpo :
        jdbc.sql("select dados::text from evento_conta where nome='chat.conexao.mensagem'")
            .query(String.class)
            .list()) {
      assertThat(json.readTree(corpo).propertyNames())
          .containsExactlyInAnyOrder("conexaoId", "mensagemId", "seq");
    }
    metadados(conexao, convite.get("encontroId").asString(), bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.cenario").value(Terraco.ID))
        .andExpect(jsonPath("$.disponivel").value(true));
  }

  @Test
  void metadadosExigemParticipanteAtual() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    String encontro = convidar(conexao, ana, "e2-metadados-0001").get("encontroId").asString();
    JsonNode consulta = ler(metadados(conexao, encontro, bia).andExpect(status().isOk()));
    assertThat(consulta.propertyNames()).containsExactlyInAnyOrder("cenario", "disponivel");
    metadados(conexao, encontro, pronta("Eva")).andExpect(status().isNotFound());
    assertThat(conexoes.desfazer(conexao, bia.id())).isTrue();
    metadados(conexao, encontro, ana).andExpect(status().isNotFound());
    aceitar(conexao, encontro, bia, "e2-metadados-0002")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));
    convite(conexao, ana, "e2-metadados-0001", Terraco.ID).andExpect(status().isNotFound());
  }

  @Test
  void identificadorDoPrivadoSemMensagemNaoAutorizaAceite() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    String encontro = privados.criar(ana.id(), Optional.of(Terraco.ID), null).encontroId();
    metadados(conexao, encontro, bia).andExpect(status().isNotFound());
    aceitar(conexao, encontro, bia, "e2-solto-0001")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));
  }

  @Test
  void somenteOutroParticipanteAceitaUmaVezSemReivindicarAssento() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    String encontro = convidar(conexao, ana, "e2-aceitar-0001").get("encontroId").asString();
    aceitar(conexao, encontro, ana, "e2-proprio-0001")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));
    aceitar(conexao, encontro, pronta("Eva"), "e2-terceiro-0001")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));
    JsonNode entrada =
        ler(aceitar(conexao, encontro, bia, "e2-aceite-0001").andExpect(status().isOk()));
    assertThat(entrada)
        .isEqualTo(json.readTree("{\"encontroId\":\"" + encontro + "\",\"cenario\":\"terraco\"}"));
    assertThat(ler(aceitar(conexao, encontro, bia, "e2-aceite-0001").andExpect(status().isOk())))
        .isEqualTo(entrada);
    aceitar(conexao, encontro, bia, "e2-aceite-0002")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));
    assertThat(historico.jogados(ana.id())).containsExactly(Terraco.ID);
    assertThat(historico.jogados(bia.id())).containsExactly(Terraco.ID);
    assertThat(
            jdbc.sql("select count(*) from participante_encontro where chegou_em is not null")
                .query(Long.class)
                .single())
        .isZero();
    metadados(conexao, encontro, bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.disponivel").value(false));
  }

  @Test
  void criadorPresenteMantemConviteDisponivelEAceitePreservaSuaPresenca() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    String encontro = convidar(conexao, ana, "e2-criador-presente").get("encontroId").asString();
    mvc.perform(
            post("/api/encontros/{id}/assento", encontro)
                .cookie(cookie(ana))
                .header(MesmaOrigem.CABECALHO, "1"))
        .andExpect(status().isOk());
    metadados(conexao, encontro, bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.disponivel").value(true));
    aceitar(conexao, encontro, bia, "e2-criador-presente-aceitar").andExpect(status().isOk());
    assertThat(
            jdbc.sql(
                    "select count(*) from participante_encontro where encontro_id=:id and assento='A' and chegou_em is not null")
                .param("id", UUID.fromString(encontro))
                .query(Long.class)
                .single())
        .isOne();
  }

  @Test
  void expiracaoPreservaMensagem() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    JsonNode convite = convidar(conexao, ana, "e2-expira-0001");
    String encontro = convite.get("encontroId").asString();
    relogio.avancar(Duration.ofMinutes(30));
    metadados(conexao, encontro, bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.disponivel").value(false));
    aceitar(conexao, encontro, bia, "e2-expira-0002")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));
    resolver(conexao, convite.get("id").asString(), bia).andExpect(status().isOk());
    assertThat(contar("mensagem_conexao")).isOne();
  }

  @Test
  void encontroRemovidoPreservaHistorico() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    JsonNode convite = convidar(conexao, ana, "e2-removido-0001");
    UUID encontro = UUID.fromString(convite.get("encontroId").asString());
    transacao.executeWithoutResult(_ -> {
      jdbc.sql("delete from participante_encontro where encontro_id=:id")
          .param("id", encontro)
          .update();
      jdbc.sql("delete from encontro where id=:id").param("id", encontro).update();
    });
    var mensagem =
        mensagens
            .porIdAutorizada(UUID.fromString(convite.get("id").asString()), conexao, bia.id())
            .orElseThrow();
    assertThat(MensagemDaConexaoVisao.de(mensagem, bia.id()).encontroId()).isEmpty();
    resolver(conexao, convite.get("id").asString(), bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tipo").value("CONVITE"))
        .andExpect(jsonPath("$.encontroId").isEmpty());
    aceitar(conexao, encontro.toString(), bia, "e2-removido-0002")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONVITE_INVALIDO"));
  }

  @Test
  void retryComSessaoRevogadaNaoRetornaDto() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    ContaDeTeste bia = pronta("Bia");
    UUID conexao = conectar(ana, bia);
    var sessaoAna =
        sessoes
            .validar(ana.cookie().substring("duora_sessao=".length()), OrigemDeTeste.LOCAL)
            .orElseThrow();
    var sessaoBia =
        sessoes
            .validar(bia.cookie().substring("duora_sessao=".length()), OrigemDeTeste.LOCAL)
            .orElseThrow();
    String encontro = convidar(conexao, ana, "e2-sessao-0001").get("encontroId").asString();
    aceitar(conexao, encontro, bia, "e2-sessao-0002").andExpect(status().isOk());
    sessoes.revogarTodas(ana.id());
    sessoes.revogarTodas(bia.id());
    assertThatThrownBy(() -> convites.criar(conexao, sessaoAna, Terraco.ID, "e2-sessao-0001"))
        .isInstanceOfSatisfying(
            bipotheking.net.duora.nucleo.ErroDeNegocio.class,
            erro ->
                assertThat(erro.codigo())
                    .isEqualTo(bipotheking.net.duora.web.CodigoWeb.NAO_AUTENTICADO));
    assertThatThrownBy(() -> convites.aceitar(conexao, sessaoBia, encontro, "e2-sessao-0002"))
        .isInstanceOfSatisfying(
            bipotheking.net.duora.nucleo.ErroDeNegocio.class,
            erro ->
                assertThat(erro.codigo())
                    .isEqualTo(bipotheking.net.duora.web.CodigoWeb.NAO_AUTENTICADO));
    convite(conexao, ana, "e2-sessao-0001", Terraco.ID).andExpect(status().isUnauthorized());
    assertThat(contar("mensagem_conexao")).isOne();
  }

  @Test
  void cenarioInvalidoConservaContratoDaFachada() throws Exception {
    ContaDeTeste ana = pronta("Ana");
    UUID conexao = conectar(ana, pronta("Bia"));
    convite(conexao, ana, "e2-cenario-0001", "lua")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("CENARIO_INVALIDO"));
    assertThat(contar("encontro")).isZero();
    assertThat(contar("mensagem_conexao")).isZero();
  }

  private ContaDeTeste pronta(String nome) {
    return contas.criar(nome, LocalDate.of(1990, 5, 10));
  }

  private ResultActions proximo(UUID conexao, ContaDeTeste conta) throws Exception {
    return mvc.perform(get("/api/conexoes/{id}/proximo-passo", conexao).cookie(cookie(conta)));
  }

  private ResultActions metadados(UUID conexao, String encontro, ContaDeTeste conta)
      throws Exception {
    return mvc.perform(
        get("/api/conexoes/{id}/convites/{encontro}", conexao, encontro).cookie(cookie(conta)));
  }

  private JsonNode convidar(UUID conexao, ContaDeTeste conta, String chave) throws Exception {
    return ler(convite(conexao, conta, chave, Terraco.ID).andExpect(status().isCreated()));
  }

  private ResultActions convite(UUID conexao, ContaDeTeste conta, String chave, String cenario)
      throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/convites", conexao)
            .cookie(cookie(conta))
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", chave)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("cenario", cenario))));
  }

  private ResultActions aceitar(UUID conexao, String encontro, ContaDeTeste conta, String chave)
      throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/convites/{encontro}/aceitar", conexao, encontro)
            .cookie(cookie(conta))
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", chave));
  }

  private JsonNode ler(ResultActions resultado) throws Exception {
    return json.readTree(resultado.andReturn().getResponse().getContentAsString());
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", conta.cookie().substring("duora_sessao=".length()));
  }
}
