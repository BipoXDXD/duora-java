package bipotheking.net.duora.e2e;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Motor de navegador das jornadas, escolhido por {@code -Dnavegador=chromium|firefox|webkit}
 * (padrão chromium). Único lugar que decide qual navegador o Playwright abre.
 */
final class Navegador {

  static final String NOME =
      System.getProperty("navegador", "chromium").strip().toLowerCase(Locale.ROOT);

  /**
   * Tecla que avança o foco por todos os elementos focáveis. O WebKit no macOS segue a preferência
   * do Safari ("Tab só percorre campos de formulário") e pula botões e links com Tab simples;
   * Option+Tab é o equivalente do sistema. No Linux (CI) e nos outros motores, Tab basta.
   */
  static final String TAB =
      "webkit".equals(NOME) && System.getProperty("os.name", "").startsWith("Mac")
          ? "Alt+Tab"
          : "Tab";

  private static final List<String> FLAGS_SWIFTSHADER =
      List.of(
          "--use-gl=angle",
          "--use-angle=swiftshader",
          "--enable-unsafe-swiftshader",
          "--ignore-gpu-blocklist");

  private Navegador() {}

  static Browser abrir(Playwright playwright) {
    if ("chromium".equals(NOME) && System.getProperty("visual.saida") != null) {
      return abrirDeterministicoWebGL(playwright);
    }
    return abrir(playwright, false, false, null);
  }

  static Browser abrirDeterministicoWebGL(Playwright playwright) {
    return abrir(playwright, false, true, null);
  }

  static Browser abrirComAudioSimulado(Playwright playwright, Path arquivoWav) {
    return abrir(playwright, true, false, Objects.requireNonNull(arquivoWav, "arquivoWav"));
  }

  private static Browser abrir(
      Playwright playwright,
      boolean audioSimulado,
      boolean webglDeterministico,
      @Nullable Path arquivoWav) {
    BrowserType tipo =
        switch (NOME) {
          case "chromium" -> playwright.chromium();
          case "firefox" -> playwright.firefox();
          case "webkit" -> playwright.webkit();
          default ->
              throw new IllegalArgumentException(
                  "navegador desconhecido: '" + NOME + "' (use chromium, firefox ou webkit)");
        };
    BrowserType.LaunchOptions opcoes = new BrowserType.LaunchOptions().setHeadless(true);
    if (webglDeterministico && "chromium".equals(NOME)) {
      opcoes.setArgs(FLAGS_SWIFTSHADER);
    }
    if ("firefox".equals(NOME)) {
      if ("1".equals(System.getenv("DUORA_FIREFOX_XVFB"))) {
        opcoes.setHeadless(false);
      }
      Map<String, Object> prefsFirefox = new LinkedHashMap<>();
      prefsFirefox.put("webgl.force-enabled", true);
      prefsFirefox.put("webgl.disabled", false);
      prefsFirefox.put("webgl.enable-webgl2", true);
      prefsFirefox.put("gfx.webrender.software", true);
      if (audioSimulado) {
        prefsFirefox.put("media.navigator.streams.fake", true);
        prefsFirefox.put("media.navigator.permission.disabled", true);
        prefsFirefox.put("media.autoplay.default", 0);
      }
      opcoes.setFirefoxUserPrefs(prefsFirefox);
    } else if (audioSimulado && "chromium".equals(NOME)) {
      Path wav = Objects.requireNonNull(arquivoWav, "arquivoWav");
      opcoes.setArgs(
          List.of(
              "--use-fake-device-for-media-stream",
              "--use-fake-ui-for-media-stream",
              "--use-file-for-fake-audio-capture=" + wav.toAbsolutePath()));
    }
    return tipo.launch(opcoes);
  }

  /** Cria WAV PCM estéreo 48 kHz senoidal de 2 s (440 Hz) para captura simulada audível. */
  static Path criarWavSenoidalTemporario(Path diretorio) {
    int taxa = 48_000;
    int canais = 2;
    int amostrasPorCanal = taxa * 2;
    byte[] wav = wavSenoidal(taxa, canais, amostrasPorCanal, 440.0, 12_000);
    Path arquivo = diretorio.resolve("senoide-440hz.wav");
    try {
      Files.write(arquivo, wav);
      return arquivo;
    } catch (IOException falha) {
      throw new IllegalStateException(
          "Não foi possível criar WAV sintético para captura E2E", falha);
    }
  }

  private static byte[] wavSenoidal(
      int taxa, int canais, int amostrasPorCanal, double frequenciaHz, int amplitude) {
    int blockAlign = canais * 2;
    int tamanhoDados = amostrasPorCanal * blockAlign;
    ByteArrayOutputStream saida = new ByteArrayOutputStream(44 + tamanhoDados);
    ByteBuffer cabecalho = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
    cabecalho.put("RIFF".getBytes(StandardCharsets.US_ASCII));
    cabecalho.putInt(36 + tamanhoDados);
    cabecalho.put("WAVE".getBytes(StandardCharsets.US_ASCII));
    cabecalho.put("fmt ".getBytes(StandardCharsets.US_ASCII));
    cabecalho.putInt(16);
    cabecalho.putShort((short) 1);
    cabecalho.putShort((short) canais);
    cabecalho.putInt(taxa);
    cabecalho.putInt(taxa * blockAlign);
    cabecalho.putShort((short) blockAlign);
    cabecalho.putShort((short) 16);
    cabecalho.put("data".getBytes(StandardCharsets.US_ASCII));
    cabecalho.putInt(tamanhoDados);
    saida.writeBytes(cabecalho.array());
    ByteBuffer pcm = ByteBuffer.allocate(tamanhoDados).order(ByteOrder.LITTLE_ENDIAN);
    for (int i = 0; i < amostrasPorCanal; i++) {
      short amostra =
          (short) Math.round(amplitude * Math.sin(2.0 * Math.PI * frequenciaHz * i / taxa));
      for (int c = 0; c < canais; c++) {
        pcm.putShort(amostra);
      }
    }
    saida.writeBytes(pcm.array());
    return saida.toByteArray();
  }
}
