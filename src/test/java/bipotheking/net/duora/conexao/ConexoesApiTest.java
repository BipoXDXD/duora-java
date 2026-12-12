package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.moderacao.Bloqueios;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.perfil.UrlDaFoto;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ConexoesApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1990, 5, 10);

  @Autowired private ContasDeTeste contas;
  @Autowired private Conexoes conexoes;
  @Autowired private Bloqueios bloqueios;
  @Autowired private FotosDeTeste fotos;
  @Autowired private JsonMapper json;

  @Test
  void incluiConexaoSemMensagens() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID id = inserir(ana.id(), bia.id());

    lista(ana)
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    [{"id":"%s","apelido":"Bia","fotoUrl":null,"naoLidas":0,
                      "ultimaMensagemEm":null,"ultimaMensagem":null,"oculta":false,
                      "avisos":true,"lembrete":null}]
                    """
                        .formatted(id),
                    JsonCompareMode.STRICT));
  }

  @Test
  void conexaoSemPerfilContinuaNaListaComFotoAprovada() throws Exception {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    UUID id = inserir(ana.id(), bia.id());
    String foto = UrlDaFoto.de(fotos.enviarAprovada(bia.id()), Variante.NITIDA);

    lista(ana)
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    [{"id":"%s","apelido":"Pessoa","fotoUrl":"%s","naoLidas":0,
                      "ultimaMensagemEm":null,"ultimaMensagem":null,"oculta":false,
                      "avisos":true,"lembrete":null}]
                    """
                        .formatted(id, foto),
                    JsonCompareMode.STRICT));
  }

  @Test
  void listaUsaUltimaSeqSnippetUnicodeEContadorDoReceptor() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    ContaDeTeste carol = contas.criar("Carol", NASCIMENTO);
    UUID comTexto = inserir(ana.id(), bia.id());
    UUID comConvite = inserir(ana.id(), carol.id());
    UUID semMensagens = inserir(ana.id(), contas.criar("Dani", NASCIMENTO).id());
    inserirMensagem(comTexto, ana.id(), 10, "TEXTO", "minha");
    inserirMensagem(comTexto, bia.id(), 20, "TEXTO", "já lida");
    inserirMensagem(comTexto, bia.id(), 30, "TEXTO", "😀".repeat(81) + "fim");
    inserirMensagem(comConvite, carol.id(), 15, "TEXTO", "convite a seguir");
    inserirMensagem(comConvite, carol.id(), 40, "CONVITE", null);
    jdbc.sql(
            """
            insert into leitura_conexao (conexao_id,conta_id,ultima_lida_seq,atualizada_em)
            values (:conexao,:conta,20,:em)
            """)
        .param("conexao", comTexto)
        .param("conta", ana.id().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();

    JsonNode lista = corpo(lista(ana).andExpect(status().isOk()));
    assertThat(lista.size()).isEqualTo(3);
    assertThat(lista.get(0).get("id").asString()).isEqualTo(comConvite.toString());
    assertThat(lista.get(0).get("ultimaMensagem").asString()).isEqualTo("Convite para um encontro");
    assertThat(lista.get(0).get("naoLidas").asInt()).isEqualTo(2);
    assertThat(lista.get(1).get("id").asString()).isEqualTo(comTexto.toString());
    assertThat(lista.get(1).get("ultimaMensagem").asString()).isEqualTo("😀".repeat(80));
    assertThat(lista.get(1).get("naoLidas").asInt()).isEqualTo(1);
    assertThat(lista.get(2).get("id").asString()).isEqualTo(semMensagens.toString());
    assertThat(lista.get(2).get("naoLidas").asInt()).isZero();
  }

  @Test
  void textosFixosDaListaSaemNoIdiomaDeQuemLe() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste semPerfil = contas.criarAtiva();
    inserirMensagem(inserir(ana.id(), semPerfil.id()), semPerfil.id(), 10, "CONVITE", null);

    mvc.perform(get("/api/conexoes").cookie(cookie(ana), new Cookie("idioma", "en")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].apelido").value("Someone"))
        .andExpect(jsonPath("$[0].ultimaMensagem").value("Invite to a hangout"));
  }

  @Test
  void pronomesEOrientacaoSaemNoIdiomaDeQuemLe() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID id = inserir(ana.id(), bia.id());
    jdbc.sql("update perfil set pronomes = 'ELA_DELA' where conta_id = :conta")
        .param("conta", bia.id().valor())
        .update();
    jdbc.sql(
            """
            insert into orientacao (conta_id, orientacao, mostrar, consentida_em)
            values (:conta, 'LESBICA', true, :agora)
            """)
        .param("conta", bia.id().valor())
        .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();

    perfil(ana, id)
        .andExpect(jsonPath("$.pronomes").value("ela/dela"))
        .andExpect(jsonPath("$.orientacao").value("Lésbica"));
    mvc.perform(
            get("/api/conexoes/" + id + "/perfil").cookie(cookie(ana), new Cookie("idioma", "en")))
        .andExpect(jsonPath("$.pronomes").value("she/her"))
        .andExpect(jsonPath("$.orientacao").value("Lesbian"));
  }

  @Test
  void ocultasVazioAntesDaExtensao() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    inserir(ana.id(), contas.criar("Bia", NASCIMENTO).id());

    mvc.perform(get("/api/conexoes").param("ocultas", "true").cookie(cookie(ana)))
        .andExpect(status().isOk())
        .andExpect(content().json("[]", JsonCompareMode.STRICT));
  }

  @Test
  void desempateSemMensagensUsaCriacaoEUuidSemSinal() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    UUID menor = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID maior = UUID.fromString("80000000-0000-0000-0000-000000000001");
    UUID recente = UUID.fromString("90000000-0000-0000-0000-000000000001");
    inserir(maior, ana.id(), contas.criar("Maior", NASCIMENTO).id());
    inserir(menor, ana.id(), contas.criar("Menor", NASCIMENTO).id());
    relogio.avancar(java.time.Duration.ofSeconds(1));
    inserir(recente, ana.id(), contas.criar("Recente", NASCIMENTO).id());

    JsonNode corpo = corpo(lista(ana).andExpect(status().isOk()));
    assertThat(
            java.util.List.of(
                corpo.get(0).get("id").asString(),
                corpo.get(1).get("id").asString(),
                corpo.get(2).get("id").asString()))
        .containsExactly(recente.toString(), menor.toString(), maior.toString());
  }

  @Test
  void perfilAlheio404() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    ContaDeTeste terceiro = contas.criarAtiva();
    UUID id = inserir(ana.id(), bia.id());

    perfil(terceiro, id)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONEXAO_INEXISTENTE"));
    perfil(terceiro, UUID.randomUUID())
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONEXAO_INEXISTENTE"));
  }

  @Test
  void perfilDaConexaoPreservaOptInSemIdentificadoresPrivados() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID id = inserir(ana.id(), bia.id());
    String foto = UrlDaFoto.de(fotos.enviarAprovada(bia.id()), Variante.NITIDA);
    jdbc.sql(
            """
            update perfil set bio = 'Gosto de conversar', pronomes = 'OUTROS',
              descricao_pronomes = 'elu/dela' where conta_id = :conta
            """)
        .param("conta", bia.id().valor())
        .update();
    jdbc.sql(
            """
            insert into orientacao (conta_id, orientacao, descricao, mostrar, consentida_em)
            values (:conta, 'OUTRA', 'canario-orientacao-privada', false, :agora)
            """)
        .param("conta", bia.id().valor())
        .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();

    perfil(ana, id)
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    {"apelido":"Bia","idade":36,"intencao":["AMIZADE"],
                     "bio":"Gosto de conversar","fotoUrl":"%s","pronomes":"elu/dela",
                     "orientacao":null,"verificado":true}
                    """
                        .formatted(foto),
                    JsonCompareMode.STRICT));
    jdbc.sql("update orientacao set mostrar = true where conta_id = :conta")
        .param("conta", bia.id().valor())
        .update();
    perfil(ana, id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.orientacao").value("canario-orientacao-privada"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"desfeita", "bloqueada", "SUSPENSA", "BANIDA"})
  void listaEPerfilRevalidamAConexao(String motivo) throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID id = inserir(ana.id(), bia.id());
    perfil(ana, id).andExpect(status().isOk());
    switch (motivo) {
      case "desfeita" -> conexoes.desfazer(id, bia.id());
      case "bloqueada" -> bloqueios.bloquear(bia.id(), ana.id());
      default ->
          jdbc.sql("update conta set estado = :estado where id = :conta")
              .param("estado", motivo)
              .param("conta", bia.id().valor())
              .update();
    }

    lista(ana).andExpect(status().isOk()).andExpect(content().json("[]", JsonCompareMode.STRICT));
    perfil(ana, id)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONEXAO_INEXISTENTE"));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void bloqueioEmQualquerSentidoNegaMesmoComVinculoAindaAtivo(boolean invertido) throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID id = inserir(ana.id(), bia.id());
    jdbc.sql("insert into bloqueio (quem, alvo, criado_em) values (:quem,:alvo,:em)")
        .param("quem", (invertido ? bia : ana).id().valor())
        .param("alvo", (invertido ? ana : bia).id().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();

    assertThat(conexoes.ativaPorId(id, ana.id())).isPresent();
    lista(ana).andExpect(status().isOk()).andExpect(content().json("[]", JsonCompareMode.STRICT));
    perfil(ana, id)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONEXAO_INEXISTENTE"));
  }

  @Test
  void consultaExigeSessao() throws Exception {
    mvc.perform(get("/api/conexoes")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/conexoes/" + UUID.randomUUID() + "/perfil"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void historico250ComGaps() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID id = inserir(ana.id(), bia.id());
    semearHistorico(id, ana, bia);

    JsonNode inicial = historico(ana, id, null, null, null);
    assertThat(ids(inicial)).containsExactlyElementsOf(idsEsperados(250, 221, -1));
    assertThat(inicial.get(0).get("seq").asLong()).isEqualTo(750);
    assertThat(inicial.get(0).get("minha").asBoolean()).isTrue();
    assertThat(inicial.get(0).get("segmentos").get(0).get("texto").asString())
        .isEqualTo("mensagem-250");

    List<String> anteriores = new ArrayList<>(ids(inicial));
    JsonNode pagina = inicial;
    while (!pagina.isEmpty()) {
      long cursor = pagina.get(pagina.size() - 1).get("seq").asLong();
      pagina = historico(ana, id, cursor, null, null);
      anteriores.addAll(ids(pagina));
    }
    assertThat(anteriores).containsExactlyElementsOf(idsEsperados(250, 1, -1));

    List<String> posteriores = new ArrayList<>();
    long cursor = 0;
    do {
      pagina = historico(ana, id, null, cursor, null);
      posteriores.addAll(ids(pagina));
      if (!pagina.isEmpty()) {
        cursor = pagina.get(pagina.size() - 1).get("seq").asLong();
      }
    } while (!pagina.isEmpty());
    assertThat(posteriores).containsExactlyElementsOf(idsEsperados(1, 250, 1));
  }

  @Test
  void cursorExclusivoEDefault100Depois() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID id = inserir(ana.id(), bia.id());
    semearHistorico(id, ana, bia);

    assertThat(ids(historico(ana, id, null, 0L, null)))
        .containsExactlyElementsOf(idsEsperados(1, 100, 1));
    assertThat(ids(historico(ana, id, 661L, null, 1))).containsExactly(new UUID(0, 220).toString());
    assertThat(ids(historico(ana, id, null, 661L, 1))).containsExactly(new UUID(0, 221).toString());
    assertThat(historico(ana, id, 1L, null, 50).isEmpty()).isTrue();
    assertThat(historico(ana, id, null, 750L, 100).isEmpty()).isTrue();
  }

  @Test
  void ultimasNaoPerdeSeqMaximaPorUsarCursorSentinela() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID id = inserir(ana.id(), bia.id());
    inserirMensagem(id, bia.id(), Long.MAX_VALUE, "TEXTO", "última sequência");

    JsonNode inicial = historico(ana, id, null, null, null);
    assertThat(inicial.size()).isEqualTo(1);
    assertThat(inicial.get(0).get("seq").asLong()).isEqualTo(Long.MAX_VALUE);
    assertThat(historico(ana, id, Long.MAX_VALUE, null, null).isEmpty()).isTrue();
  }

  @Test
  void conviteHistoricoSemEncontroNaoCarregaTextoNemToken() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID id = inserir(ana.id(), bia.id());
    inserirMensagem(id, bia.id(), 20, "CONVITE", null);

    JsonNode convite = historico(ana, id, null, null, null).get(0);
    assertThat(convite.propertyNames())
        .containsExactlyInAnyOrder(
            "id", "seq", "minha", "tipo", "segmentos", "encontroId", "criadaEm");
    assertThat(convite.get("tipo").asString()).isEqualTo("CONVITE");
    assertThat(convite.get("segmentos").isEmpty()).isTrue();
    assertThat(convite.get("encontroId").isNull()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "antes=0", "antes=-1", "depois=-1", "antes=1&depois=0", "limite=0",
        "limite=51", "antes=1&limite=51", "depois=0&limite=101", "antes=x", "depois=x"
      })
  void cursorInvalido400(String consulta) throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    UUID id = inserir(ana.id(), contas.criar("Bia", NASCIMENTO).id());
    mvc.perform(get("/api/conexoes/" + id + "/mensagens?" + consulta).cookie(cookie(ana)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.codigo").value("CORPO_INVALIDO"));
  }

  @Test
  void historicoVazioDistingueParticipanteDeAlheioERevogado() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    ContaDeTeste terceiro = contas.criarAtiva();
    UUID id = inserir(ana.id(), bia.id());
    assertThat(historico(ana, id, null, null, null).isEmpty()).isTrue();
    mvc.perform(get("/api/conexoes/" + id + "/mensagens").cookie(cookie(terceiro)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONEXAO_INEXISTENTE"));
    conexoes.desfazer(id, bia.id());
    mvc.perform(get("/api/conexoes/" + id + "/mensagens").cookie(cookie(ana)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("CONEXAO_INEXISTENTE"));
  }

  private JsonNode historico(ContaDeTeste conta, UUID id, Long antes, Long depois, Integer limite)
      throws Exception {
    MockHttpServletRequestBuilder pedido =
        get("/api/conexoes/" + id + "/mensagens").cookie(cookie(conta));
    if (antes != null) {
      pedido.param("antes", antes.toString());
    }
    if (depois != null) {
      pedido.param("depois", depois.toString());
    }
    if (limite != null) {
      pedido.param("limite", limite.toString());
    }
    JsonNode resposta = corpo(mvc.perform(pedido).andExpect(status().isOk()));
    assertThat(resposta.propertyNames()).containsExactly("mensagens");
    return resposta.get("mensagens");
  }

  private static List<String> ids(JsonNode mensagens) {
    return IntStream.range(0, mensagens.size())
        .mapToObj(i -> mensagens.get(i).get("id").asString())
        .toList();
  }

  private static List<String> idsEsperados(int primeiro, int ultimo, int passo) {
    return IntStream.iterate(primeiro, n -> passo > 0 ? n <= ultimo : n >= ultimo, n -> n + passo)
        .mapToObj(n -> new UUID(0, n).toString())
        .toList();
  }

  private void semearHistorico(UUID conexao, ContaDeTeste ana, ContaDeTeste bia) {
    jdbc.sql(
            """
            insert into mensagem_conexao (id,seq,conexao_id,autor,tipo,texto,criada_em)
            overriding system value
            select lpad(to_hex(n),32,'0')::uuid,n*3,:conexao,
              case when n%2=0 then :ana else :bia end,'TEXTO','mensagem-'||n,
              cast(:em as timestamptz) - make_interval(secs => n)
            from generate_series(1,250) n
            """)
        .param("conexao", conexao)
        .param("ana", ana.id().valor())
        .param("bia", bia.id().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
  }

  private void inserirMensagem(
      UUID conexao,
      ContaId autor,
      long seq,
      String tipo,
      @org.jspecify.annotations.Nullable String texto) {
    jdbc.sql(
            """
            insert into mensagem_conexao (id,seq,conexao_id,autor,tipo,texto,criada_em)
            overriding system value values (:id,:seq,:conexao,:autor,:tipo,:texto,:em)
            """)
        .param("id", UUID.randomUUID())
        .param("seq", seq)
        .param("conexao", conexao)
        .param("autor", autor.valor())
        .param("tipo", tipo)
        .param("texto", texto)
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
  }

  private ResultActions lista(ContaDeTeste conta) throws Exception {
    return mvc.perform(get("/api/conexoes").cookie(cookie(conta)));
  }

  private ResultActions perfil(ContaDeTeste conta, UUID id) throws Exception {
    return mvc.perform(get("/api/conexoes/" + id + "/perfil").cookie(cookie(conta)));
  }

  private JsonNode corpo(ResultActions resposta) throws Exception {
    return json.readTree(resposta.andReturn().getResponse().getContentAsString());
  }

  private UUID inserir(ContaId a, ContaId b) {
    UUID id = UUID.randomUUID();
    inserir(id, a, b);
    return id;
  }

  private void inserir(UUID id, ContaId a, ContaId b) {
    ParDeContas par = ParDeContas.de(a, b);
    jdbc.sql("insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id,:a,:b,:em)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
