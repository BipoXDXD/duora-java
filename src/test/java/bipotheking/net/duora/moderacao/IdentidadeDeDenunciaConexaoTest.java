package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.OrigemDeTeste;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeDenuncias;
import bipotheking.net.duora.moderacao.dominio.SituacaoDenuncia;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

class IdentidadeDeDenunciaConexaoTest extends BancoDeTeste {

  private static final UUID CONEXAO = UUID.fromString("abcdefab-1234-4567-8abc-abcdefabcdef");
  private static final UUID MENSAGEM = UUID.fromString("fedcba98-7654-4321-8def-fedcbafedcba");

  enum Entrada {
    HTTP,
    REGISTRAR
  }

  record Cenario(ContaDeTeste denunciante, ContaDeTeste denunciado) {}

  @Autowired private ContasDeTeste contas;
  @Autowired private Denuncias denuncias;
  @Autowired private RepositorioDeDenuncias repositorio;
  @Autowired private Sessoes sessoes;
  @Autowired private List<PoliticaDeRetencao> politicas;
  @Autowired private JsonMapper json;

  static Stream<Arguments> contextosEEntradas() {
    return Stream.of(TipoDeContextoDenuncia.CONEXAO, TipoDeContextoDenuncia.MENSAGEM_CONEXAO)
        .flatMap(tipo ->
            Stream.of(Entrada.values())
                .flatMap(entrada ->
                    Stream.of(false, true)
                        .map(maiusculaPrimeiro -> Arguments.of(tipo, entrada, maiusculaPrimeiro))));
  }

  @ParameterizedTest(name = "{0} / {1} / maiúscula primeiro = {2}")
  @MethodSource("contextosEEntradas")
  void equivalenciaUuidCompartilhaIdDenunciaECopia(
      TipoDeContextoDenuncia tipo, Entrada entrada, boolean maiusculaPrimeiro) throws Exception {
    Cenario cenario = cenario();
    String canonica = referencia(tipo).toString();
    String maiuscula = canonica.toUpperCase(Locale.ROOT);
    String primeiraReferencia = maiusculaPrimeiro ? maiuscula : canonica;
    String segundaReferencia = maiusculaPrimeiro ? canonica : maiuscula;

    UUID primeira = registrar(entrada, cenario, tipo, primeiraReferencia);
    UUID segunda = registrar(entrada, cenario, tipo, segundaReferencia);
    long copiasEsperadas = tipo == TipoDeContextoDenuncia.MENSAGEM_CONEXAO ? 1L : 0L;

    assertSoftly(verificar -> {
      verificar
          .assertThat(segunda)
          .as("a mesma fonte conserva o ID da denúncia")
          .isEqualTo(primeira);
      verificar.assertThat(contar("denuncia")).as("chave única sem depender da caixa").isOne();
      verificar.assertThat(contar("evidencia_mensagem_conexao")).isEqualTo(copiasEsperadas);
      verificar
          .assertThat(jdbc.sql("select contexto_ref from denuncia").query(String.class).list())
          .as("a referência persistida usa o UUID canônico")
          .containsExactly(canonica);
    });
  }

  static Stream<Arguments> entradasDeRetry() {
    return Stream.of(Entrada.values())
        .flatMap(inicial -> Stream.of(Entrada.values()).map(retry -> Arguments.of(inicial, retry)));
  }

  @ParameterizedTest(name = "inicial = {0} / retry = {1}")
  @MethodSource("entradasDeRetry")
  void retryResolvidoComUuidEquivalenteNaoRecriaEvidencia(Entrada inicial, Entrada retry)
      throws Exception {
    Cenario cenario = cenario();
    UUID primeira =
        registrar(inicial, cenario, TipoDeContextoDenuncia.MENSAGEM_CONEXAO, MENSAGEM.toString());
    assertThat(contar("evidencia_mensagem_conexao")).isOne();
    assertThat(repositorio.resolver(primeira, SituacaoDenuncia.CONFIRMADA, 0, relogio.instant()))
        .isTrue();
    relogio.avancar(Duration.ofDays(30).plusSeconds(1));
    PoliticaDeRetencao politica =
        politicas.stream()
            .filter(p -> p.nome().equals("evidencias-de-denuncia"))
            .findFirst()
            .orElseThrow();
    assertThat(politica.expirar(relogio.instant().minus(politica.prazo()))).isOne();
    assertThat(contar("evidencia_mensagem_conexao")).isZero();
    assertThat(contar("mensagem_conexao")).isOne();
    cenario = autenticarNovamente(cenario);
    mvc.perform(
            get("/api/conexoes/{id}/mensagens/{mensagem}", CONEXAO, MENSAGEM)
                .cookie(cookie(cenario.denunciante())))
        .andExpect(status().isOk());

    UUID repetida =
        registrar(
            retry,
            cenario,
            TipoDeContextoDenuncia.MENSAGEM_CONEXAO,
            MENSAGEM.toString().toUpperCase(Locale.ROOT));

    assertSoftly(verificar -> {
      verificar
          .assertThat(repetida)
          .as("retry referencia a denúncia resolvida")
          .isEqualTo(primeira);
      verificar.assertThat(contar("denuncia")).isOne();
      verificar
          .assertThat(contar("evidencia_mensagem_conexao"))
          .as("coleta não é contornada mudando a caixa do UUID")
          .isZero();
    });
  }

  @ParameterizedTest
  @EnumSource(
      value = TipoDeContextoDenuncia.class,
      names = {"CONEXAO", "MENSAGEM_CONEXAO"})
  void referenciaUuidInvalidaContinua404(TipoDeContextoDenuncia tipo) throws Exception {
    Cenario cenario = cenario();

    pedido(cenario.denunciante(), tipo, "nao-e-uuid").andExpect(status().isNotFound());

    assertThat(contar("denuncia")).isZero();
    assertThat(contar("evidencia_mensagem_conexao")).isZero();
  }

  @ParameterizedTest
  @EnumSource(
      value = TipoDeContextoDenuncia.class,
      names = {"ENCONTRO", "MENSAGEM_ENCONTRO", "IMAGEM_ENCONTRO"})
  void demaisTiposPreservamReferenciaTextual(TipoDeContextoDenuncia tipo) {
    assertThat(new ContextoDenuncia(tipo, "ABCDEF-referencia-legada").referencia())
        .isEqualTo("ABCDEF-referencia-legada");
  }

  private Cenario cenario() {
    ContaDeTeste ana = contas.criarAtiva();
    ContaDeTeste bia = contas.criarAtiva();
    ParDeContas par = ParDeContas.de(ana.id(), bia.id());
    jdbc.sql("insert into conexao (id,conta_menor,conta_maior,criada_em) values (:id,:a,:b,:em)")
        .param("id", CONEXAO)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into mensagem_conexao (id,conexao_id,autor,tipo,texto,criada_em)
            values (:id,:conexao,:autor,'TEXTO','texto sintético',:em)
            """)
        .param("id", MENSAGEM)
        .param("conexao", CONEXAO)
        .param("autor", bia.id().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    return new Cenario(ana, bia);
  }

  private Cenario autenticarNovamente(Cenario cenario) {
    ContaDeTeste atual =
        new ContaDeTeste(
            cenario.denunciante().id(),
            "duora_sessao=" + sessoes.abrir(cenario.denunciante().id(), OrigemDeTeste.LOCAL));
    return new Cenario(atual, cenario.denunciado());
  }

  private static UUID referencia(TipoDeContextoDenuncia tipo) {
    return tipo == TipoDeContextoDenuncia.CONEXAO ? CONEXAO : MENSAGEM;
  }

  private UUID registrar(
      Entrada entrada, Cenario cenario, TipoDeContextoDenuncia tipo, String referencia)
      throws Exception {
    if (entrada == Entrada.HTTP) {
      String resposta =
          pedido(cenario.denunciante(), tipo, referencia)
              .andExpect(status().isCreated())
              .andReturn()
              .getResponse()
              .getContentAsString();
      return UUID.fromString(json.readTree(resposta).get("id").asString());
    }
    return denuncias.registrar(
        new NovaDenuncia(
            cenario.denunciante().id(),
            cenario.denunciado().id(),
            MotivoDenuncia.ASSEDIO,
            Optional.empty(),
            new ContextoDenuncia(tipo, referencia)));
  }

  private ResultActions pedido(ContaDeTeste quem, TipoDeContextoDenuncia tipo, String referencia)
      throws Exception {
    return mvc.perform(
        post("/api/denuncias")
            .cookie(cookie(quem))
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                json.writeValueAsString(
                    Map.of(
                        "motivo",
                        "ASSEDIO",
                        "contexto",
                        Map.of("tipo", tipo.name(), "id", referencia)))));
  }

  private long contar(String tabela) {
    return jdbc.sql("select count(*) from " + tabela).query(Long.class).single();
  }

  private static Cookie cookie(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
