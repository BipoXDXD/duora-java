package bipotheking.net.duora.e2e.smoke;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ReducedMotion;
import com.microsoft.playwright.options.RequestOptions;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Configuração do smoke e2e contra uma URL alvo ({@code -Dduora.url}), sem subir servidor local.
 */
final class AmbienteDeSmoke {

  private static final int LARGURA = 1440;
  private static final int ALTURA = 900;

  private final URI baseUri;
  private final String urlBase;
  private final String segredoTeste;
  private final boolean inseguro;
  private final boolean semVoz;

  private AmbienteDeSmoke(
      URI baseUri, String urlBase, String segredoTeste, boolean inseguro, boolean semVoz) {
    this.baseUri = baseUri;
    this.urlBase = urlBase;
    this.segredoTeste = segredoTeste;
    this.inseguro = inseguro;
    this.semVoz = semVoz;
  }

  static AmbienteDeSmoke carregar() {
    String urlBruta = System.getProperty("duora.url", "").strip();
    if (urlBruta.isEmpty()) {
      throw new IllegalStateException(
          "Propriedade obrigatória ausente: -Dduora.url=https://meetduora.com");
    }
    String normalizada = urlBruta.endsWith("/") ? urlBruta : urlBruta + "/";
    URI uri = URI.create(normalizada);
    String host = uri.getHost();
    if (host == null || host.isBlank()) {
      throw new IllegalStateException("duora.url inválida: " + urlBruta);
    }
    boolean ehLocal = ehHostLocal(host);
    boolean inseguroPedido =
        Boolean.parseBoolean(System.getProperty("duora.smoke.inseguro", "false"));
    if (inseguroPedido && !ehLocal) {
      throw new IllegalStateException(
          "duora.smoke.inseguro=true só é permitido contra localhost/127.0.0.1");
    }
    String segredo = System.getProperty("duora.teste.segredo", "").strip();
    boolean semVoz = Boolean.parseBoolean(System.getProperty("duora.smoke.semVoz", "false"));
    return new AmbienteDeSmoke(uri, normalizada, segredo, inseguroPedido && ehLocal, semVoz);
  }

  private static boolean ehHostLocal(String host) {
    String h = host.toLowerCase(Locale.ROOT);
    return "localhost".equals(h) || "127.0.0.1".equals(h) || "::1".equals(h) || "[::1]".equals(h);
  }

  String url(String caminhoRelativo) {
    String limpo = caminhoRelativo.startsWith("/") ? caminhoRelativo.substring(1) : caminhoRelativo;
    return urlBase + limpo;
  }

  boolean ehLocalhost() {
    String host = baseUri.getHost();
    return host != null && ehHostLocal(host);
  }

  boolean semVoz() {
    return semVoz;
  }

  boolean inseguro() {
    return inseguro;
  }

  String segredoTeste() {
    if (segredoTeste.isEmpty()) {
      throw new IllegalStateException(
          "Propriedade obrigatória ausente para contas de teste: -Dduora.teste.segredo=...");
    }
    return segredoTeste;
  }

  Browser abrirChromium(Playwright playwright) {
    return playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
  }

  Browser abrirChromiumComAudioSimulado(Playwright playwright, Path arquivoWav) {
    return playwright
        .chromium()
        .launch(
            new BrowserType.LaunchOptions()
                .setHeadless(true)
                .setArgs(
                    List.of(
                        "--use-fake-device-for-media-stream",
                        "--use-fake-ui-for-media-stream",
                        "--use-file-for-fake-audio-capture=" + arquivoWav.toAbsolutePath())));
  }

  BrowserContext novoContexto(Browser browser, ServiceWorkerPolicy swPolicy) {
    Browser.NewContextOptions opcoes =
        new Browser.NewContextOptions()
            .setViewportSize(LARGURA, ALTURA)
            .setReducedMotion(ReducedMotion.REDUCE)
            .setServiceWorkers(swPolicy);
    if (inseguro) {
      opcoes.setIgnoreHTTPSErrors(true);
    }
    return browser.newContext(opcoes);
  }

  ContaDeSmoke novaConta(BrowserContext contexto) {
    String email = "smoke-" + UUID.randomUUID() + "@teste.duora.invalid";
    APIResponse resposta =
        contexto
            .request()
            .post(
                url("api/teste/sessao"),
                RequestOptions.create()
                    .setHeader("X-Duora", "1")
                    .setHeader("Authorization", "Bearer " + segredoTeste())
                    .setData(Map.of("email", email, "nascimento", "1995-01-01")));
    try {
      if (resposta.status() != 200) {
        throw new IllegalStateException(
            "Falha ao abrir sessão de teste em /api/teste/sessao: HTTP "
                + resposta.status()
                + " - "
                + resposta.text());
      }
    } finally {
      resposta.dispose();
    }
    return new ContaDeSmoke(email, contexto, this);
  }

  static Path criarWavSenoidalTemporario(Path diretorio) throws IOException {
    int taxa = 48_000;
    int canais = 2;
    int amostrasPorCanal = taxa * 2;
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
      short amostra = (short) Math.round(12_000 * Math.sin(2.0 * Math.PI * 440.0 * i / taxa));
      for (int c = 0; c < canais; c++) {
        pcm.putShort(amostra);
      }
    }
    saida.writeBytes(pcm.array());
    Path arquivo = diretorio.resolve("smoke-senoide-440hz.wav");
    Files.write(arquivo, saida.toByteArray());
    return arquivo;
  }
}
