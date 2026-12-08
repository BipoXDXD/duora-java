package bipotheking.net.duora.game;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O {@code cenario.json} e o {@code cena/cena3d.json} de cada cenário, servidos ao front, espelham
 * o {@link Cenario} correspondente: os valores esperados saem do lado Java, nunca de cópias à mão.
 */
class CenarioJsonTest {

  private static final Pattern MARCADOR = Pattern.compile("\\{([^{}.]*)(?:\\.([^{}]*))?}");
  private static final Set<String> NOMES_DAS_PESSOAS = Set.of("nomeA", "nomeB");
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private record PecaEspelhada(String id, String assento, String zona, boolean obrigatoria) {}

  record CasoDeCenario(Cenario cenario, Map<String, String> exemplo) {
    Path pasta() {
      return Path.of("src", "main", "resources", "static", "assets", "cenarios", cenario.id());
    }

    JsonNode json() {
      return ler(pasta().resolve("cenario.json"));
    }

    JsonNode cena3d() {
      return ler(pasta().resolve("cena").resolve("cena3d.json"));
    }

    @Override
    public String toString() {
      return cenario.id();
    }
  }

  static Stream<CasoDeCenario> cenarios() {
    Composicao terracoCompleta =
        Composicao.vazia()
            .com(Terraco.TELESCOPIO, Terraco.C1)
            .com(Terraco.BANCO, Terraco.C2)
            .com(Terraco.MANTA, Terraco.L1)
            .com(Terraco.LANTERNA, Terraco.R1);
    Composicao praiaCompleta =
        Composicao.vazia()
            .com(Praia.CADEIRA, Praia.C1)
            .com(Praia.FOGUEIRA, Praia.C2)
            .com(Praia.GUARDA_SOL, Praia.L1)
            .com(Praia.TOCHA, Praia.R1);
    return Stream.of(
        new CasoDeCenario(
            Terraco.CENARIO,
            Terraco.CENARIO.desfecho().de(terracoCompleta, Terraco.CENARIO).valores()),
        new CasoDeCenario(
            Praia.CENARIO, Praia.CENARIO.desfecho().de(praiaCompleta, Praia.CENARIO).valores()));
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void idENomeIguaisAoCenario(CasoDeCenario caso) {
    JsonNode json = caso.json();
    assertThat(List.of(json.get("id").stringValue(), json.get("nome").stringValue()))
        .containsExactly(caso.cenario().id(), caso.cenario().nome());
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void textosObrigatoriosPresentes(CasoDeCenario caso) {
    JsonNode textos = caso.json().get("textos");
    assertThat(textos).isNotNull();
    assertThat(textos.propertyNames())
        .containsExactlyInAnyOrder("noLocal", "retirar", "tituloCena", "acaoAbertura", "pronto");
    for (JsonNode valor : textos.values()) {
      assertThat(valor.stringValue()).isNotBlank();
    }
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void pecasIguaisAoCenario(CasoDeCenario caso) {
    List<PecaEspelhada> doJson =
        caso.json().get("pecas").properties().stream()
            .map(peca ->
                new PecaEspelhada(
                    peca.getKey(),
                    peca.getValue().get("assento").stringValue(),
                    peca.getValue().get("zona").stringValue(),
                    peca.getValue().get("obrigatoria").booleanValue()))
            .toList();
    List<PecaEspelhada> doCenario =
        caso.cenario().pecas().stream()
            .map(peca ->
                new PecaEspelhada(
                    peca.id(), peca.dono().name(), peca.zona().id(), peca.obrigatoria()))
            .toList();

    assertThat(doJson).containsExactlyElementsOf(doCenario);
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void lugaresIguaisAoCenario(CasoDeCenario caso) {
    assertThat(caso.json().get("lugares").propertyNames())
        .containsExactlyElementsOf(idsDosLugares(caso.cenario()));
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void zonasIguaisAsDosLugaresDoCenario(CasoDeCenario caso) {
    List<String> zonas =
        caso.cenario().lugares().stream().map(lugar -> lugar.zona().id()).distinct().toList();

    assertThat(caso.json().get("zonas").propertyNames()).containsExactlyElementsOf(zonas);
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void cena3dTemPontoEFallbackDeCadaLugarECameraEPosters(CasoDeCenario caso) {
    JsonNode cena3d = caso.cena3d();
    assertThat(cena3d.get("versao").intValue()).isEqualTo(1);
    assertThat(cena3d.get("tema").stringValue()).isEqualTo(caso.cenario().id());
    assertThat(cena3d.get("camera").propertyNames())
        .containsExactlyInAnyOrder("desktop", "mobile", "parallaxMax");
    assertThat(cena3d.get("lugares").propertyNames())
        .containsExactlyElementsOf(idsDosLugares(caso.cenario()));
    for (JsonNode lugar : cena3d.get("lugares").values()) {
      assertThat(lugar.get("pos")).hasSize(3);
      assertThat(lugar.get("fallback").propertyNames()).containsExactlyInAnyOrder("x", "y");
    }
    assertThat(cena3d.get("props").propertyNames())
        .containsAll(caso.cenario().pecas().stream().map(Peca::id).toList());
    assertThat(cena3d.get("posters").propertyNames())
        .containsExactlyInAnyOrder("crepusculo", "noite");
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void legendaSoUsaChavesDoResultadoENomesDasPessoas(CasoDeCenario caso) {
    Set<String> conhecidas = new HashSet<>(caso.exemplo().keySet());
    conhecidas.addAll(NOMES_DAS_PESSOAS);

    assertThat(marcadoresDaLegenda(caso.json()))
        .isNotEmpty()
        .extracting(marcador -> marcador.group(1))
        .isSubsetOf(conhecidas);
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void legendaSoLeCampoDePecaDeChaveQueGuardaUmaPeca(CasoDeCenario caso) {
    assertThat(marcadoresDaLegenda(caso.json()))
        .filteredOn(marcador -> marcador.group(2) != null)
        .extracting(marcador -> caso.exemplo().get(marcador.group(1)))
        .isNotEmpty()
        .allSatisfy(valor -> assertThat(caso.cenario().peca(valor)).isPresent());
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void somDasNotasTemArquivo(CasoDeCenario caso) {
    List<String> sons =
        caso.json().get("revelacao").properties().stream()
            .flatMap(peca -> peca.getValue().values().stream())
            .filter(efeito -> efeito.get("tipo").stringValue().equals("notas"))
            .map(efeito -> efeito.get("som").stringValue())
            .toList();

    assertThat(sons)
        .isNotEmpty()
        .allSatisfy(
            som -> assertThat(caso.pasta().resolve("audio").resolve(som + ".mp3")).isRegularFile());
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void aberturaIgualAoCenario(CasoDeCenario caso) {
    assertThat(
            Optional.ofNullable(caso.json().get("abertura")).map(a -> a.get("tipo").stringValue()))
        .isEqualTo(caso.cenario().abertura().map(DefinicaoDeAbertura::tipo));
  }

  @ParameterizedTest
  @MethodSource("cenarios")
  void aberturaUsaUmLugarDoCenarioPorAssentoEUmPropDaCena3d(CasoDeCenario caso) {
    JsonNode abertura = caso.json().get("abertura");

    assertThat(abertura.get("lugares").propertyNames()).containsExactlyInAnyOrder("A", "B");
    assertThat(abertura.get("lugares").values())
        .extracting(JsonNode::stringValue)
        .allSatisfy(lugar -> assertThat(idsDosLugares(caso.cenario())).contains(lugar));
    assertThat(caso.cena3d().get("props").propertyNames())
        .contains(abertura.get("modelo").stringValue());
  }

  private static List<String> idsDosLugares(Cenario cenario) {
    return cenario.lugares().stream().map(Lugar::id).toList();
  }

  private static List<MatchResult> marcadoresDaLegenda(JsonNode json) {
    JsonNode legenda = json.get("legenda");
    return Stream.of("titulo", "texto")
        .map(campo -> legenda.get(campo).stringValue())
        .flatMap(modelo -> MARCADOR.matcher(modelo).results())
        .toList();
  }

  private static JsonNode ler(Path arquivo) {
    try {
      return MAPPER.readTree(Files.readString(arquivo));
    } catch (IOException erro) {
      throw new UncheckedIOException(erro);
    }
  }
}
