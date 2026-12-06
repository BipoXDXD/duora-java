package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.web.CodigoWeb;
import bipotheking.net.duora.web.LimiteDeTaxa;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

class ChatDaConexaoApiTest extends CenarioDeChatDaConexao {

  @Autowired private Conexoes conexoes;
  @Autowired private ChatDaConexao chat;
  @Autowired private Sessoes sessoes;
  @Autowired private LimiteDeTaxa limiteLocal;
  @Autowired private EntityManager entityManager;
  @Autowired private TransactionTemplate transacao;

  @Test
  void envioEResolucaoUsamVisaoDoParticipante() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);

    JsonNode enviada =
        enviarERetornar(conexao, ana, "texto-visao-0001", "oi https://exemplo.com/a.");
    assertThat(enviada.get("minha").asBoolean()).isTrue();
    assertThat(enviada.get("tipo").asString()).isEqualTo("TEXTO");
    assertThat(enviada.get("encontroId").isNull()).isTrue();
    List<String> chaves = new ArrayList<>();
    enviada.propertyNames().forEach(chaves::add);
    assertThat(chaves)
        .containsExactlyInAnyOrder(
            "id", "seq", "minha", "tipo", "segmentos", "encontroId", "criadaEm");
    resolver(conexao, enviada.get("id").asString(), bia)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.minha").value(false))
        .andExpect(jsonPath("$.segmentos[0].texto").value("oi "))
        .andExpect(jsonPath("$.segmentos[1].dominio").value("exemplo.com"))
        .andExpect(jsonPath("$.segmentos[2].texto").value("."));
  }

  @Test
  void retryEReplayRevalidamAConexao() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    String texto = "conteudo-privado-revogavel";
    JsonNode primeira = enviarERetornar(conexao, ana, "texto-retry-0001", "  " + texto + "  ");
    assertThat(enviarERetornar(conexao, ana, "texto-retry-0001", texto)).isEqualTo(primeira);
    assertThat(contar("mensagem_conexao")).isOne();
    String marcador =
        jdbc.sql(
                "select resposta::text from chave_de_idempotencia where chave = 'texto-retry-0001'")
            .query(String.class)
            .single();
    assertThat(json.readTree(marcador).size()).isEqualTo(2);
    assertThat(marcador)
        .contains(primeira.get("id").asString(), conexao.toString())
        .doesNotContain(texto, "segmentos");
    List<String> eventos =
        jdbc.sql(
                "select dados::text from evento_conta where nome = 'chat.conexao.mensagem' order by seq")
            .query(String.class)
            .list();
    assertThat(eventos)
        .hasSize(2)
        .allSatisfy(dados -> {
          JsonNode evento = json.readTree(dados);
          assertThat(evento.size()).isEqualTo(3);
          assertThat(evento.get("conexaoId").asString()).isEqualTo(conexao.toString());
          assertThat(evento.get("mensagemId").asString()).isEqualTo(primeira.get("id").asString());
          assertThat(evento.get("seq").asLong()).isEqualTo(primeira.get("seq").asLong());
          assertThat(dados).doesNotContain(texto, "segmentos", "autor");
        });

    assertThat(conexoes.desfazer(conexao, bia.id())).isTrue();

    resolver(conexao, primeira.get("id").asString(), ana).andExpect(status().isNotFound());
    enviar(conexao, ana, "texto-retry-0001", texto).andExpect(status().isNotFound());
    assertThat(contar("mensagem_conexao")).isOne();
    assertThat(
            jdbc.sql("select dados::text from evento_conta where nome = 'chat.conexao.mensagem'")
                .query(String.class)
                .list())
        .allSatisfy(dados -> assertThat(dados).doesNotContain(texto, "segmentos"));
  }

  @Test
  void textoValidaCodePointsEControles() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());

    enviar(conexao, ana, "texto-limite-0001", "😀".repeat(1000)).andExpect(status().isCreated());
    for (String invalido :
        List.of("😀".repeat(1001), "   ", "oi\u202Emundo", "oi\u0001mundo", "oi\u2066mundo")) {
      enviar(conexao, ana, "texto-invalido-" + UUID.randomUUID(), invalido)
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.codigo").value("TEXTO_INVALIDO"));
    }
    assertThat(contar("mensagem_conexao")).isOne();
  }

  @Test
  void decimaPrimeiraRecebe429() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    UUID primeira = conectar(ana, contas.criarAtiva());
    UUID segunda = conectar(ana, contas.criarAtiva());
    for (int i = 0; i < 10; i++) {
      enviar(i % 2 == 0 ? primeira : segunda, ana, "texto-taxa-000" + i, "mensagem " + i)
          .andExpect(status().isCreated());
    }
    enviar(primeira, ana, "texto-taxa-0010", "onze")
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_TAXA"));
  }

  @Test
  void recriarBaldeLocalNaoLiberaDecimoPrimeiroEnvio() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());
    for (int i = 0; i < 10; i++) {
      enviar(conexao, ana, "texto-global-000" + i, "mensagem " + i).andExpect(status().isCreated());
    }
    relogio.avancar(Duration.ofSeconds(11));
    ReflectionTestUtils.invokeMethod(limiteLocal, "esquecerBaldes");

    enviar(conexao, ana, "texto-global-0010", "onze")
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.codigo").value("LIMITE_DE_TAXA"));
    assertThat(contar("mensagem_conexao")).isEqualTo(10);

    transacao.executeWithoutResult(status ->
        entityManager
            .createNativeQuery(
                """
                update mensagem_conexao set admitida_em = clock_timestamp() - interval '11 seconds'
                where autor = :autor
                """)
            .setParameter("autor", ana.id().valor())
            .executeUpdate());
    enviar(conexao, ana, "texto-global-0010", "onze").andExpect(status().isCreated());
    assertThat(contar("mensagem_conexao")).isEqualTo(11);
  }

  @Test
  void chaveIncluiContaEConexaoERejeitaOutraImpressao() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID primeira = conectar(ana, bia);
    UUID segunda = conectar(ana, contas.criarAtiva());
    enviar(primeira, ana, "texto-escopo-0001", "um").andExpect(status().isCreated());
    enviar(primeira, ana, "texto-escopo-0001", "dois")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("CHAVE_DE_IDEMPOTENCIA_REUSADA"));
    enviar(segunda, ana, "texto-escopo-0001", "dois").andExpect(status().isCreated());
    enviar(primeira, bia, "texto-escopo-0001", "três").andExpect(status().isCreated());
    assertThat(contar("mensagem_conexao")).isEqualTo(3);
  }

  @Test
  void terceiroEReferenciaDeOutraConexaoRecebem404() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ContaDeTeste carol = contas.criarAtiva();
    UUID primeira = conectar(ana, bia);
    UUID segunda = conectar(ana, carol);
    JsonNode mensagem = enviarERetornar(primeira, ana, "texto-acesso-0001", "reservado");

    resolver(primeira, mensagem.get("id").asString(), carol).andExpect(status().isNotFound());
    resolver(segunda, mensagem.get("id").asString(), ana).andExpect(status().isNotFound());
    enviar(primeira, carol, "texto-acesso-0002", "intruso").andExpect(status().isNotFound());
  }

  @Test
  void sessaoRevogadaNaoReutilizaSucessoIdempotente() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());
    JsonNode mensagem = enviarERetornar(conexao, ana, "texto-sessao-0001", "reservado");
    jdbc.sql("delete from sessao where conta_id = :conta")
        .param("conta", ana.id().valor())
        .update();
    enviar(conexao, ana, "texto-sessao-0001", "reservado").andExpect(status().isUnauthorized());
    resolver(conexao, mensagem.get("id").asString(), ana).andExpect(status().isUnauthorized());
  }

  @Test
  void contextoDeSessaoAntigoNaoResolveRetryConfirmado() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    UUID conexao = conectar(ana, contas.criarAtiva());
    SessaoAtiva contexto =
        sessoes.validar(ana.cookie().split("=", 2)[1], OrigemDeTeste.LOCAL).orElseThrow();
    JsonNode mensagem = enviarERetornar(conexao, ana, "texto-contexto-0001", "reservado");
    jdbc.sql("delete from sessao where conta_id = :conta")
        .param("conta", ana.id().valor())
        .update();

    assertThatThrownBy(() -> chat.enviar(conexao, contexto, "reservado", "texto-contexto-0001"))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoWeb.NAO_AUTENTICADO));
    assertThatThrownBy(() ->
            chat.resolver(
                new ReferenciaDeMensagemDaConexao(
                    conexao, UUID.fromString(mensagem.get("id").asString())),
                contexto))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoWeb.NAO_AUTENTICADO));
    assertThat(contar("mensagem_conexao")).isOne();
  }
}
