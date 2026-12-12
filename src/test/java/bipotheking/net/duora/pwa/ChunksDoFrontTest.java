package bipotheking.net.duora.pwa;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A divisão do bundle que os testes de navegador supõem: o laço de polling num chunk próprio (a
 * sonda do PollingIT o reconhece pela pilha), React Router e TanStack Query num chunk da casca de
 * conta que o terraço não baixa, o detector de prova de vida do Amplify num chunk só dele, baixado
 * só na captura da verificação, e CSS sem {@code :has()}, que celulares com navegador mais antigo
 * não entendem.
 */
class ChunksDoFrontTest {

  private static final String CHUNK_DO_AMPLIFY = "app/verificacao-amplify-[^/]+\\.js";
  private static final String CHUNK_DO_MOTOR_3D = "app/motor-3d-[^/]+\\.js";
  private static final String CHUNK_DO_FALSO = "app/DetectorFalso-[^/]+\\.js";

  /** Fora Amplify e motor-3d, nenhum JS passa do teto de aviso do Vite (500 KB sem gzip). */
  private static final long TETO_DOS_OUTROS_CHUNKS = 512_000;

  private static final long TETO_DO_MOTOR_3D = 768_000;

  @Test
  void pollingTemChunkProprio() {
    List<String> chunks =
        Estaticos.arquivos().stream()
            .filter(caminho -> caminho.matches("app/polling-[^/]+\\.js"))
            .toList();

    assertThat(chunks).hasSize(1);
  }

  @Test
  void cascaDeContaForaDoJsInicial() {
    List<String> chunks =
        Estaticos.arquivos().stream()
            .filter(caminho -> caminho.matches("app/casca-de-conta-[^/]+\\.js"))
            .toList();

    assertThat(chunks).hasSize(1);
    assertThat(Estaticos.jsInicial()).noneMatch(url -> url.contains("casca-de-conta"));
  }

  /**
   * As telas de perfil (Etapa 3) entram por {@code lazy}: o JS inicial não traz nem o cliente da
   * API de perfil, e cada tela tem seu chunk, abaixo do teto de aviso.
   */
  @Test
  void telasDoPerfilForaDoJsInicial() {
    List<String> meuPerfil =
        jsDoApp().stream().filter(c -> c.matches("app/MeuPerfil-[^/]+\\.js")).toList();
    List<String> doPerfil =
        jsDoApp().stream()
            .filter(c ->
                c.matches(
                    "app/(LayoutDoPerfil|MeuPerfil|Preferencias|Namoro|Orientacao"
                        + "|PerfilDeOutraPessoa)-[^/]+\\.js"))
            .toList();

    assertThat(meuPerfil).hasSize(1);
    assertThat(doPerfil).allMatch(c -> tamanho(c) <= TETO_DOS_OUTROS_CHUNKS);
    assertThat(Estaticos.jsInicial())
        .map(url -> url.substring(1))
        .noneMatch(c -> Estaticos.texto(c).contains("/perfil/localizacao"));
  }

  /**
   * O inglês da primeira tela e o leitor do cenário: fora do JS inicial, que tem teto, e no shell,
   * para a página abrir sem rede.
   */
  @ParameterizedTest
  @CsvSource({"inicial\\.en, Terms of Use", "ler, cena3d"})
  void partesSobDemandaDaPrimeiraTelaFicamNoShell(String nome, String conteudo) {
    String chunk = chunkUnico("app/" + nome + "-[^/]+\\.js");

    assertThat(Estaticos.jsInicial()).doesNotContain("/" + chunk);
    assertThat(Estaticos.shell()).contains("/" + chunk);
    assertThat(Estaticos.texto(chunk)).contains(conteudo);
  }

  @Test
  void amplifyNumChunkProprioForaDoJsInicial() {
    List<String> chunks = jsDoApp().stream().filter(c -> c.matches(CHUNK_DO_AMPLIFY)).toList();

    assertThat(chunks).hasSize(1);
    assertThat(Estaticos.texto(chunks.getFirst())).contains("FaceLivenessDetector");
    assertThat(Estaticos.jsInicial()).noneMatch(url -> url.contains("verificacao-amplify"));
    // Nem a casca nem o chunk da rota carregam o Amplify: ele só baixa na captura.
    assertThat(Estaticos.texto(chunkUnico("app/casca-de-conta-[^/]+\\.js")))
        .doesNotContain("FaceLivenessDetector");
    assertThat(Estaticos.texto(chunkUnico("app/VerificacaoPagina-[^/]+\\.js")))
        .doesNotContain("FaceLivenessDetector");
  }

  /**
   * O DetectorAmplify importa o chunk do Amplify; a volta fecharia um ciclo, e o chunk do Amplify
   * seria avaliado antes do corpo do DetectorAmplify, com as dependências que moram nele ainda
   * indefinidas ("u is not a function" na captura).
   */
  @Test
  void chunkDoAmplifyNaoImportaODetector() {
    Pattern importDoDetector = Pattern.compile("(from|import)\\s*[\"'`]\\./DetectorAmplify-");

    assertThat(importDoDetector.matcher(Estaticos.texto(chunkUnico(CHUNK_DO_AMPLIFY))).find())
        .as("Import do DetectorAmplify no chunk do Amplify")
        .isFalse();
  }

  @Test
  void motor3dNumChunkProprioForaDoJsInicial() {
    String motor = chunkUnico(CHUNK_DO_MOTOR_3D);

    assertThat(tamanho(motor)).isLessThanOrEqualTo(TETO_DO_MOTOR_3D);
    assertThat(Estaticos.jsInicial()).noneMatch(url -> url.contains("motor-3d"));
    assertThat(Estaticos.texto(chunkUnico("app/casca-de-conta-[^/]+\\.js")))
        .doesNotContain("motor-3d");
    Pattern importDoInicial = Pattern.compile("(from|import)\\s*[\"'`]\\./index-");
    assertThat(importDoInicial.matcher(Estaticos.texto(motor)).find())
        .as("Import de volta para o chunk inicial no motor-3d")
        .isFalse();
  }

  private static String chunkUnico(String padrao) {
    List<String> achados = jsDoApp().stream().filter(c -> c.matches(padrao)).toList();
    assertThat(achados).as("Chunk %s", padrao).hasSize(1);
    return achados.getFirst();
  }

  @Test
  void soOChunkDoAmplifyEMotor3dPassamDe500KB() {
    List<String> grandes =
        jsDoApp().stream()
            .filter(c -> !c.matches(CHUNK_DO_AMPLIFY) && !c.matches(CHUNK_DO_MOTOR_3D))
            .filter(c -> tamanho(c) > TETO_DOS_OUTROS_CHUNKS)
            .toList();

    assertThat(jsDoApp()).anyMatch(c -> c.matches(CHUNK_DO_AMPLIFY));
    assertThat(grandes).as("Chunks acima de %d bytes", TETO_DOS_OUTROS_CHUNKS).isEmpty();
  }

  /** D-F2: o detector falso vem do modo que o servidor manda, nunca de um gancho global. */
  @Test
  void nenhumGanchoGlobalNoBundle() {
    assertThat(jsDoApp()).isNotEmpty();
    assertThat(jsDoApp()).filteredOn(c -> Estaticos.texto(c).contains("__duora")).isEmpty();
  }

  @Test
  void detectorFalsoSoPorImportDinamico() {
    List<String> falsos = jsDoApp().stream().filter(c -> c.matches(CHUNK_DO_FALSO)).toList();

    assertThat(falsos).hasSize(1);
    String arquivo = falsos.getFirst().substring("app/".length());
    // O Rolldown escreve o caminho entre aspas ou crases.
    String caminho = "[\"'`]\\./" + Pattern.quote(arquivo) + "[\"'`]";
    Pattern importDinamico = Pattern.compile("import\\(" + caminho + "\\)");
    Pattern importEstatico = Pattern.compile("(from|import)\\s*" + caminho);
    assertThat(jsDoApp())
        .as("Import dinâmico do detector falso")
        .anyMatch(c -> importDinamico.matcher(Estaticos.texto(c)).find());
    assertThat(jsDoApp())
        .as("Import estático do detector falso")
        .noneMatch(c -> importEstatico.matcher(Estaticos.texto(c)).find());
    assertThat(jsDoApp())
        .filteredOn(c -> !c.equals(falsos.getFirst()))
        .noneMatch(c -> Estaticos.texto(c).contains("Modo de teste: nenhuma câmera é usada."));
    assertThat(Estaticos.jsInicial()).noneMatch(url -> url.contains("DetectorFalso"));
  }

  @Test
  void cssSemHas() {
    List<String> css =
        Estaticos.arquivos().stream()
            .filter(caminho -> caminho.startsWith("app/") && caminho.endsWith(".css"))
            .toList();

    assertThat(css).isNotEmpty();
    assertThat(css).filteredOn(caminho -> Estaticos.texto(caminho).contains(":has(")).isEmpty();
  }

  private static List<String> jsDoApp() {
    return Estaticos.arquivos().stream()
        .filter(caminho -> caminho.startsWith("app/") && caminho.endsWith(".js"))
        .toList();
  }

  private static long tamanho(String caminho) {
    try {
      return Files.size(Estaticos.RAIZ.resolve(caminho));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
