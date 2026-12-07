package bipotheking.net.duora.pwa;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A lista SHELL do sw.js e os assets 3D do cena3d.json conferem com os arquivos servidos: um item
 * faltando quebra o install do worker inteiro, e modelos/posters/miniaturas/motor-3d ficam fora do
 * shell inicial para respeitar o orçamento inicial.
 */
class ShellDoServiceWorkerTest {

  private static final Set<String> CARREGADOS_PELO_INDEX = Set.of("modulepreload", "stylesheet");

  @Test
  void todaEntradaDoShellExisteEmStatic() {
    List<String> ausentes =
        Estaticos.shell().stream()
            .filter(url -> !Files.isRegularFile(Estaticos.RAIZ.resolve(arquivoDaUrl(url))))
            .toList();

    assertThat(ausentes).as("Entradas do SHELL sem arquivo em static/").isEmpty();
  }

  @Test
  void todoArquivoCitadoNoIndexEstaNoShell() {
    Stream<String> scripts =
        Estaticos.tagsDoIndex("script").stream()
            .map(tag -> tag.get("src"))
            .filter(Objects::nonNull);
    Stream<String> links =
        Estaticos.tagsDoIndex("link").stream()
            .filter(tag -> CARREGADOS_PELO_INDEX.contains(tag.get("rel")))
            .map(tag -> tag.get("href"));
    List<String> citados = Stream.concat(scripts, links).toList();

    assertThat(citados).isNotEmpty();
    assertThat(Estaticos.shell()).containsAll(citados);
  }

  /**
   * A verificação vive num documento próprio, com a CSP dela; e o motor-3d/modelos 3D são lazy e
   * entram apenas em cache de runtime.
   */
  @Test
  void shellNaoGuardaAVerificacaoNemOMotor3d() {
    assertThat(Estaticos.shell()).isNotEmpty();
    assertThat(Estaticos.shell())
        .noneMatch(url -> url.startsWith("/verificacao"))
        .noneMatch(url -> url.contains("verificacao-amplify"))
        .noneMatch(url -> url.contains("Detector"))
        .noneMatch(url -> url.contains("VerificacaoPagina"))
        .noneMatch(url -> url.contains("motor-3d"))
        .noneMatch(url -> url.endsWith(".glb"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"terraco", "praia"})
  void cadaCenarioTemModelosGlbMiniaturasEPosters(String cenarioId) {
    String base = "assets/cenarios/" + cenarioId;
    String cena3d = Estaticos.texto(base + "/cena/cena3d.json");
    Map<String, Map<String, Object>> props = JsonPath.read(cena3d, "$.props");
    Map<String, String> posters = JsonPath.read(cena3d, "$.posters");

    List<String> esperados = new ArrayList<>();
    props.forEach((peca, prop) -> {
      String modelo = String.valueOf(prop.get("modelo"));
      esperados.add("%s/modelos/%s.glb".formatted(base, modelo));
      esperados.add("%s/miniaturas/%s.webp".formatted(base, peca));
    });
    posters.values().forEach(poster -> esperados.add("%s/%s".formatted(base, poster)));

    assertThat(props).isNotEmpty();
    assertThat(posters).containsKeys("crepusculo", "noite");
    assertThat(esperados)
        .filteredOn(caminho -> !Files.isRegularFile(Estaticos.RAIZ.resolve(caminho)))
        .as("Assets 3D/miniaturas/posters ausentes para %s", cenarioId)
        .isEmpty();
  }

  /** O servidor entrega o index.html na raiz. */
  private static String arquivoDaUrl(String url) {
    return url.equals("/") ? "index.html" : url.substring(1);
  }
}
