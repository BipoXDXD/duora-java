package bipotheking.net.duora.encontro.persistencia;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.RetratoGravado;
import bipotheking.net.duora.encontro.RetratoGravado.ParticipanteGravado;
import bipotheking.net.duora.encontro.RetratoGravado.PedidoDeEncerrarGravado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoConvidado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoPresenca;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.EmAndamento;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.Encerrado;
import bipotheking.net.duora.encontro.dominio.MotivoEncerramento;
import bipotheking.net.duora.encontro.dominio.PedidoDeEncerrar;
import bipotheking.net.duora.game.Abertura;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Composicao;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Fase;
import bipotheking.net.duora.game.Peca;
import bipotheking.net.duora.game.Sinal;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.perfil.FotoId;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class RetratoJsonTest {
  private static final Instant INICIO = Instant.parse("2026-12-01T12:00:00Z");
  private static final String ANA = "00000000-0000-4000-8000-000000000001";
  private static final String BIA = "00000000-0000-4000-8000-000000000002";
  private static final String FOTO = "00000000-0000-4000-8000-000000000003";
  private final JsonMapper json = JsonMapper.builder().build();
  private final RetratoJson codec =
      new RetratoJson(json, new CatalogoDeCenarios(List.of(Terraco.CENARIO)));

  @Test
  void idaEVoltaPreservaOEstado() {
    RetratoGravado original = montando();

    RetratoGravado restaurado = codec.ler(codec.escrever(original), "terraco");

    assertThat(restaurado).isEqualTo(original);
    assertThat(restaurado.jogo().composicao().lugares()).hasSize(3);
    assertThat(restaurado.jogo().sinalAtivoEm(INICIO.plusSeconds(20))).isPresent();
    assertThat(restaurado.jogo().prontos()).containsExactly(Assento.A);
    assertThat(restaurado.participantes().get(Assento.A).fotoEleita())
        .contains(new FotoId(UUID.fromString(FOTO)));
    assertThat(restaurado.participantes().get(Assento.B).fotoEleita()).isEmpty();
  }

  @Test
  void leDocumentoIndependenteDoEscritor() {
    assertThat(codec.ler(documento(), "terraco")).isEqualTo(montando());
  }

  @Test
  void campoDesconhecidoEIgnorado() {
    String futuro =
        documento()
            .replace("\"formato\":1", "\"campoFuturo\":{\"valor\":42},\"formato\":1")
            .replace("\"versao\":7", "\"extraDoJogo\":true,\"versao\":7")
            .replace("\"apelido\":\"Ana\"", "\"extraDaPessoa\":true,\"apelido\":\"Ana\"");

    assertThat(codec.ler(futuro, "terraco")).isEqualTo(montando());
  }

  @Test
  void formatoDiferenteDe1Falha() {
    assertInvalido(documento().replace("\"formato\":1", "\"formato\":2"));
  }

  @Test
  void escritorUsaIdsDoCatalogoEFotoEleitaExplicitaSemContatoOuSegredo() {
    JsonNode documento = json.readTree(codec.escrever(montando()));

    assertThat(documento.propertyNames())
        .containsExactlyInAnyOrder(
            "formato",
            "faseDoEncontro",
            "jogo",
            "participantes",
            "pedidoDeEncerrar",
            "consentimentoDeImagens");
    assertThat(documento.get("formato").intValue()).isEqualTo(1);
    assertThat(documento.get("jogo").get("composicao").get("telescopio").asString())
        .isEqualTo("C1");
    assertThat(documento.get("participantes").get(0).get("fotoEleita").asString()).isEqualTo(FOTO);
    assertThat(documento.get("participantes").get(1).has("fotoEleita")).isTrue();
    assertThat(documento.get("participantes").get(1).get("fotoEleita").isNull()).isTrue();
    assertThat(codec.escrever(montando()))
        .doesNotContain("ultimoContato", "resumoToken", "cookie", "convite", "@class");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("documentosInvalidos")
  void cargaInvalidaERecusadaSemExporDados(String nome, String carga) {
    assertInvalido(carga);
  }

  @Test
  void cenarioDesconhecidoNaoReconstroiObjetosArbitrarios() {
    assertThatThrownBy(() -> codec.ler(documento(), "fora-do-catalogo"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Retrato de encontro inválido.");
  }

  @Test
  void escritorRecusaVersaoNegativaEmVezDeGravarEstadoInvalido() {
    RetratoGravado r = montando();
    Estado invalido =
        new Estado(
            r.jogo().fase(), -1, r.jogo().composicao(), r.jogo().prontos(), r.jogo().sinal());

    assertThatThrownBy(() ->
            codec.escrever(
                new RetratoGravado(
                    r.faseDoEncontro(),
                    invalido,
                    r.participantes(),
                    r.pedidoDeEncerrar(),
                    r.consentimentoDeImagens())))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Retrato de encontro inválido.");
  }

  @Test
  void aguardandoConvidadoPreservaEleicaoVaziaSemInventarB() {
    ParticipanteGravado a =
        new ParticipanteGravado(
            Assento.A, new ContaId(UUID.fromString(ANA)), "Ana", Optional.empty());
    RetratoGravado original =
        new RetratoGravado(
            "AGUARDANDO_CONVIDADO",
            Estado.inicial(),
            Map.of(Assento.A, a),
            Optional.empty(),
            Set.of());

    assertThat(codec.ler(codec.escrever(original), "terraco")).isEqualTo(original);
  }

  @Test
  void revelacaoPreservaComposicaoProntosEPedidoDeAjuste() {
    RetratoGravado r = montando();
    Estado revelado =
        new Estado(
            new Fase.Revelado(Optional.of(Assento.B)),
            8,
            new Composicao(
                Map.of(
                    Terraco.TELESCOPIO,
                    Terraco.C1,
                    Terraco.BANCO,
                    Terraco.C2,
                    Terraco.MANTA,
                    Terraco.L1,
                    Terraco.LANTERNA,
                    Terraco.R2)),
            Set.of(Assento.A, Assento.B),
            Optional.empty());
    RetratoGravado original =
        new RetratoGravado(
            r.faseDoEncontro(), revelado, r.participantes(), Optional.empty(), Set.of());

    assertThat(codec.ler(codec.escrever(original), "terraco")).isEqualTo(original);
  }

  @Test
  void labelFuturaDoEncontroEConservadaComoDadoSemInferirAtivo() {
    RetratoGravado r = montando();
    RetratoGravado futuro =
        new RetratoGravado(
            "FASE_FUTURA",
            r.jogo(),
            r.participantes(),
            r.pedidoDeEncerrar(),
            r.consentimentoDeImagens());

    assertThat(codec.ler(codec.escrever(futuro), "terraco")).isEqualTo(futuro);
  }

  @Test
  void toleranciaDoDocumentoNaoMudaOMapperDeCorposDaApi() {
    JsonMapper estrito =
        JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    RetratoJson local = new RetratoJson(estrito, new CatalogoDeCenarios(List.of(Terraco.CENARIO)));

    assertThat(
            local.ler(
                documento().replace("\"formato\":1", "\"futuro\":true,\"formato\":1"), "terraco"))
        .isEqualTo(montando());
    assertThatThrownBy(
            () -> estrito.readValue("{\"valor\":\"x\",\"extra\":true}", CorpoEstrito.class))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  void escritorNaoGravaPecaSemRepresentacaoNoCatalogo() {
    RetratoGravado r = montando();
    Peca intrusa = new Peca("fora-do-catalogo", Assento.A, Terraco.CENTRO, true);
    Estado jogo =
        new Estado(
            r.jogo().fase(),
            7,
            new Composicao(Map.of(intrusa, Terraco.C1)),
            Set.of(),
            Optional.empty());

    assertThatThrownBy(() ->
            codec.escrever(
                new RetratoGravado(
                    r.faseDoEncontro(), jogo, r.participantes(), Optional.empty(), Set.of())))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Retrato de encontro inválido.");
  }

  @Test
  void escritorNaoProduzRevelacaoQueOLeitorRecusariaComoIncompleta() {
    RetratoGravado r = montando();
    Estado incompleto =
        new Estado(
            new Fase.Revelado(),
            7,
            r.jogo().composicao(),
            Set.of(Assento.A, Assento.B),
            Optional.empty());

    assertThatThrownBy(() ->
            codec.escrever(
                new RetratoGravado(
                    r.faseDoEncontro(), incompleto, r.participantes(), Optional.empty(), Set.of())))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Retrato de encontro inválido.");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fasesNativasValidas")
  void faseNativaEAvisoFinalSobrevivemIdaEVolta(
      String nome, RetratoGravado original, String trechoEsperado) {
    String jsonEscrito = codec.escrever(original);

    assertThat(jsonEscrito).contains(trechoEsperado);
    assertThat(codec.ler(jsonEscrito, "terraco")).isEqualTo(original);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fasesNativasInvalidas")
  void faseNativaInvalidaERecusada(String nome, String carga) {
    assertInvalido(carga);
  }

  private static Stream<Arguments> fasesNativasValidas() {
    ParticipanteGravado a =
        new ParticipanteGravado(
            Assento.A, new ContaId(UUID.fromString(ANA)), "Ana", Optional.empty());
    ParticipanteGravado b =
        new ParticipanteGravado(
            Assento.B, new ContaId(UUID.fromString(BIA)), "Bia", Optional.empty());
    Map<Assento, ParticipanteGravado> par = Map.of(Assento.A, a, Assento.B, b);
    Estado montando =
        new Estado(new Fase.Montando(), 2, new Composicao(Map.of()), Set.of(), Optional.empty());
    return Stream.of(
        Arguments.of(
            "AguardandoConvidado",
            new RetratoGravado(
                "AGUARDANDO_CONVIDADO",
                Estado.inicial(),
                Map.of(Assento.A, a),
                Optional.empty(),
                Set.of(),
                Optional.of(new AguardandoConvidado(INICIO)),
                false),
            "\"faseNativa\""),
        Arguments.of(
            "AguardandoPresenca",
            new RetratoGravado(
                "AGUARDANDO_PRESENCA:A",
                Estado.inicial(),
                par,
                Optional.empty(),
                Set.of(),
                Optional.of(new AguardandoPresenca(INICIO, Set.of(Assento.A))),
                false),
            "\"presentes\":[\"A\"]"),
        Arguments.of(
            "EmAndamentoComPedidoEAviso",
            new RetratoGravado(
                "EM_ANDAMENTO",
                montando,
                par,
                Optional.of(new PedidoDeEncerrarGravado(Assento.B, INICIO.plusSeconds(1500))),
                Set.of(Assento.A),
                Optional.of(
                    new EmAndamento(
                        INICIO,
                        Optional.of(new PedidoDeEncerrar(Assento.B, INICIO.plusSeconds(1500))))),
                true),
            "\"avisoFinalEnviado\":true"),
        Arguments.of(
            "EncerradoComQuem",
            new RetratoGravado(
                "ENCERRADO",
                montando,
                par,
                Optional.empty(),
                Set.of(),
                Optional.of(
                    new Encerrado(
                        MotivoEncerramento.SAIU, INICIO.plusSeconds(100), Optional.of(Assento.A))),
                false),
            "\"motivo\":\"SAIU\""),
        Arguments.of(
            "EncerradoPorAcordoSemQuem",
            new RetratoGravado(
                "ENCERRADO",
                montando,
                par,
                Optional.empty(),
                Set.of(),
                Optional.of(
                    new Encerrado(
                        MotivoEncerramento.ACORDO, INICIO.plusSeconds(200), Optional.empty())),
                true),
            "\"motivo\":\"ACORDO\""));
  }

  private static Stream<Arguments> fasesNativasInvalidas() {
    return Stream.of(
        Arguments.of(
            "faseNativa com tipo desconhecido",
            documentoComFaseNativa("{\"tipo\":\"DESCONHECIDA\"}")),
        Arguments.of(
            "faseNativa AguardandoConvidado com participante B presente",
            documentoComFaseNativa(
                "{\"tipo\":\"AGUARDANDO_CONVIDADO\",\"abertoEm\":\"2026-12-01T12:00:00Z\"}")),
        Arguments.of(
            "faseNativa AguardandoPresenca sem pareadoEm",
            documentoComFaseNativa("{\"tipo\":\"AGUARDANDO_PRESENCA\",\"presentes\":[\"A\"]}")),
        Arguments.of(
            "faseNativa EmAndamento sem iniciadoEm ISO",
            documentoComFaseNativa("{\"tipo\":\"EM_ANDAMENTO\",\"iniciadoEm\":123}")),
        Arguments.of(
            "faseNativa Encerrado com motivo desconhecido",
            documentoComFaseNativa(
                "{\"tipo\":\"ENCERRADO\",\"motivo\":\"INVENTADO\",\"em\":\"2026-12-01T12:05:00Z\"}")),
        Arguments.of(
            "avisoFinalEnviado não booleano",
            documento()
                .replace(
                    "\"consentimentoDeImagens\":[\"A\"]",
                    "\"consentimentoDeImagens\":[\"A\"],\"avisoFinalEnviado\":\"sim\"")));
  }

  private static String documentoComFaseNativa(String faseNativa) {
    return documento()
        .replace(
            "\"consentimentoDeImagens\":[\"A\"]",
            "\"consentimentoDeImagens\":[\"A\"],\"faseNativa\":" + faseNativa);
  }

  private record CorpoEstrito(String valor) {}

  private void assertInvalido(String carga) {
    assertThatThrownBy(() -> codec.ler(carga, "terraco"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Retrato de encontro inválido.")
        .hasNoCause()
        .satisfies(erro ->
            assertThat(erro.toString()).doesNotContain("Ana", "Bia", ANA, BIA, FOTO, carga));
  }

  private static Stream<Arguments> documentosInvalidos() {
    return Stream.of(
        Arguments.of("JSON malformado", "{"),
        Arguments.of("raiz nula", "null"),
        Arguments.of("formato ausente", documento().replace("\"formato\":1,", "")),
        Arguments.of("formato textual", documento().replace("\"formato\":1", "\"formato\":\"1\"")),
        Arguments.of("versão negativa", documento().replace("\"versao\":7", "\"versao\":-1")),
        Arguments.of("versão ausente", documento().replace("\"versao\":7,", "")),
        Arguments.of("versão fracionária", documento().replace("\"versao\":7", "\"versao\":7.5")),
        Arguments.of(
            "fase do jogo desconhecida", documento().replace("\"MONTANDO\"", "\"DESCONHECIDA\"")),
        Arguments.of("fase do encontro vazia", documento().replace("\"EM_ANDAMENTO\"", "\"\"")),
        Arguments.of(
            "fase do encontro numérica",
            documento().replace("\"faseDoEncontro\":\"EM_ANDAMENTO\"", "\"faseDoEncontro\":42")),
        Arguments.of(
            "peça fora do catálogo", documento().replace("\"telescopio\"", "\"peca-inexistente\"")),
        Arguments.of(
            "lugar fora do catálogo", documento().replace("\"C1\"", "\"lugar-inexistente\"")),
        Arguments.of(
            "zona errada", documento().replace("\"telescopio\":\"C1\"", "\"telescopio\":\"L2\"")),
        Arguments.of(
            "dois objetos no mesmo lugar",
            documento().replace("\"lanterna\":\"R2\"", "\"lanterna\":\"L1\"")),
        Arguments.of(
            "sinal do próprio dono",
            documento().replace("\"deAssento\":\"A\"", "\"deAssento\":\"B\"")),
        Arguments.of("conta não UUID", documento().replace(ANA, "0123456789abcdef")),
        Arguments.of("foto não UUID", documento().replace(FOTO, "0123456789abcdef")),
        Arguments.of("eleição da foto ausente", documento().replace(",\"fotoEleita\":null", "")),
        Arguments.of(
            "duas pessoas no mesmo assento",
            documento().replace("\"assento\":\"B\"", "\"assento\":\"A\"")),
        Arguments.of("mesma conta nos dois lados", documento().replace(BIA, ANA)),
        Arguments.of(
            "apelido vazio", documento().replace("\"apelido\":\"Ana\"", "\"apelido\":\"\"")),
        Arguments.of(
            "apelido numérico", documento().replace("\"apelido\":\"Ana\"", "\"apelido\":42")),
        Arguments.of(
            "consentimento sem assento",
            documento()
                .replace(
                    "\"consentimentoDeImagens\":[\"A\"]", "\"consentimentoDeImagens\":[\"C\"]")),
        Arguments.of(
            "consentimento ordinal não é assento",
            documento()
                .replace("\"consentimentoDeImagens\":[\"A\"]", "\"consentimentoDeImagens\":[0]")),
        Arguments.of(
            "participante ordinal não é assento",
            documento().replace("\"assento\":\"A\"", "\"assento\":0")),
        Arguments.of(
            "sinal sem instante ISO",
            documento().replace("\"expiraEm\":\"2026-12-01T12:00:30Z\"", "\"expiraEm\":1")),
        Arguments.of(
            "pedido sem instante",
            documento().replace("\"em\":\"2026-12-01T12:00:10Z\"", "\"em\":null")),
        Arguments.of(
            "pedido sem instante ISO",
            documento().replace("\"em\":\"2026-12-01T12:00:10Z\"", "\"em\":1")),
        Arguments.of("abertura sem booleano", documento().replace("\"acesa\":true", "\"acesa\":1")),
        Arguments.of(
            "abertura acesa sem conclusão",
            documento()
                .replace("\"concluidaEm\":\"2026-12-01T12:00:02Z\"", "\"concluidaEm\":null")));
  }

  private static RetratoGravado montando() {
    Abertura abertura =
        new Abertura(
            INICIO,
            Map.of(Assento.A, INICIO, Assento.B, INICIO.plusSeconds(2)),
            Optional.of(INICIO.plusSeconds(2)),
            true);
    Estado jogo =
        new Estado(
            new Fase.Montando(Optional.of(abertura)),
            7,
            new Composicao(
                Map.of(
                    Terraco.TELESCOPIO,
                    Terraco.C1,
                    Terraco.MANTA,
                    Terraco.L1,
                    Terraco.LANTERNA,
                    Terraco.R2)),
            Set.of(Assento.A),
            Optional.of(
                new Sinal(Terraco.LANTERNA, Assento.A, Terraco.L2, INICIO.plusSeconds(30))));
    return new RetratoGravado(
        "EM_ANDAMENTO",
        jogo,
        Map.of(
            Assento.A,
            new ParticipanteGravado(
                Assento.A,
                new ContaId(UUID.fromString(ANA)),
                "Ana",
                Optional.of(new FotoId(UUID.fromString(FOTO)))),
            Assento.B,
            new ParticipanteGravado(
                Assento.B, new ContaId(UUID.fromString(BIA)), "Bia", Optional.empty())),
        Optional.of(new PedidoDeEncerrarGravado(Assento.B, INICIO.plusSeconds(10))),
        Set.of(Assento.A));
  }

  private static String documento() {
    return """
    {"formato":1,"faseDoEncontro":"EM_ANDAMENTO",
    "jogo":{"fase":"MONTANDO","versao":7,"composicao":{"telescopio":"C1","manta":"L1","lanterna":"R2"},"prontos":["A"],
    "sinal":{"peca":"lanterna","deAssento":"A","destino":"L2","expiraEm":"2026-12-01T12:00:30Z"},
    "abertura":{"iniciadaEm":"2026-12-01T12:00:00Z","toques":{"A":"2026-12-01T12:00:00Z","B":"2026-12-01T12:00:02Z"},"concluidaEm":"2026-12-01T12:00:02Z","acesa":true},"pedidoDeAjuste":null},
    "participantes":[{"assento":"A","conta":"00000000-0000-4000-8000-000000000001","apelido":"Ana","fotoEleita":"00000000-0000-4000-8000-000000000003"},
    {"assento":"B","conta":"00000000-0000-4000-8000-000000000002","apelido":"Bia","fotoEleita":null}],
    "pedidoDeEncerrar":{"de":"B","em":"2026-12-01T12:00:10Z"},"consentimentoDeImagens":["A"]}
    """;
  }
}
