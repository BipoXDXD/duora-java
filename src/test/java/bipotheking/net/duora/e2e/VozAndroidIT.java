package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.ComAudioSimulado;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.e2e.VozPagina.EstatisticasDeVoz;
import com.microsoft.playwright.Page;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Integração local contra emulador Android real: executada explicitamente via {@code -Pe2e
 * -Dit.test=VozAndroidIT -Dandroid=true}, subindo {@code coturn} e invocando {@code
 * scripts/android/voz-check.mjs}.
 */
@ComAudioSimulado
@Import(ConexoesDeTeste.class)
class VozAndroidIT extends ContaE2eBase {

  private static final int PORTA_TURN = 3478;
  private static final Object LOCK = new Object();
  private static volatile @Nullable CoturnRelayLocal coturn;

  @Value("${local.server.port}")
  private int porta;

  @Autowired private ConexoesDeTeste conexoes;
  @Autowired private JsonMapper json;

  @TempDir Path temporarios;

  @DynamicPropertySource
  static void registrarTurn(DynamicPropertyRegistry registry) throws Exception {
    CoturnRelayLocal ativo = garantirCoturn();
    registry.add("duora.turn.provedor", () -> "coturn");
    registry.add("duora.turn.urls", () -> "turn:127.0.0.1:" + PORTA_TURN + "?transport=tcp");
    registry.add("duora.turn.segredo", ativo::segredo);
  }

  @AfterAll
  static void encerrarCoturn() {
    synchronized (LOCK) {
      if (coturn != null) {
        coturn.close();
        coturn = null;
      }
    }
  }

  private static CoturnRelayLocal garantirCoturn() throws Exception {
    synchronized (LOCK) {
      if (coturn == null) {
        coturn = new CoturnRelayLocal();
      }
      return coturn;
    }
  }

  @Test
  void chamadaEntreDesktopEEmuladorAndroidViaRelay(Participantes participantes) throws Exception {
    if (!"true".equals(System.getProperty("android"))) {
      throw new IllegalStateException("VozAndroidIT exige -Dandroid=true");
    }
    Path script = Path.of("scripts/android/voz-check.mjs");
    assertThat(Files.exists(script)).as("script Android em %s", script).isTrue();

    String adb = resolverAdb();
    String portaAvd = System.getenv("DUORA_AVD_PORTA");
    String serial = "emulator-" + (portaAvd == null || portaAvd.isBlank() ? "5580" : portaAvd);

    Path saidaAndroid = Path.of("target/android");
    Files.createDirectories(saidaAndroid);
    Path relatorio = saidaAndroid.resolve("voz-relatorio.json");
    Files.deleteIfExists(relatorio);
    Path desktopPng = saidaAndroid.resolve("voz-desktop.png");
    Files.deleteIfExists(desktopPng);

    var cenario = conexoes.criar();
    TerracoPagina desktop =
        Contas.comConta(participantes.novo(VozPagina.sondas(true, false)), cenario.ana(), raiz());
    participantes.permitirMicrofone(desktop);
    new ConexoesPagina(desktop).abrirConversa(raiz(), cenario.conexao());
    VozPagina vozDesktop = new VozPagina(desktop);

    // Credencial entregue por arquivo privado 0600, nunca via argumento ou log.
    Path arquivoSessao =
        Files.createFile(
            temporarios.resolve("sessao-android.json"),
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    Map<String, String> sessao = new LinkedHashMap<>();
    sessao.put("cookie", cenario.bia().cookie());
    sessao.put("caminho", "/conexoes/" + cenario.conexao());
    Files.writeString(arquivoSessao, json.writeValueAsString(sessao), StandardCharsets.UTF_8);

    Path desktopResumoTmp = temporarios.resolve("desktop-resumo.tmp.json");
    Path desktopResumo = temporarios.resolve("desktop-resumo.json");

    executarAdb(adb, serial, "reverse", "tcp:" + PORTA_TURN, "tcp:" + PORTA_TURN);
    vozDesktop.botao("Ligar por voz").click();

    Path logAndroid = saidaAndroid.resolve("voz-check.log");
    Files.deleteIfExists(logAndroid);

    Process processo =
        new ProcessBuilder(
                List.of(
                    "frontend/node/node",
                    script.toString(),
                    "--porta",
                    Integer.toString(porta),
                    "--sessao",
                    arquivoSessao.toAbsolutePath().toString(),
                    "--papel",
                    "destinatario",
                    "--desktop-resumo",
                    desktopResumo.toAbsolutePath().toString()))
            .redirectErrorStream(true)
            .redirectOutput(logAndroid.toFile())
            .start();
    try {
      await()
          .atMost(Duration.ofSeconds(45))
          .pollInterval(Duration.ofMillis(300))
          .untilAsserted(() -> {
            assertThat(processo.isAlive())
                .as("voz-check.mjs encerrou antes de aceitar chamada")
                .isTrue();
            assertThat(vozDesktop.botao("Ligar microfone").isVisible()).isTrue();
          });

      desktop
          .page()
          .waitForFunction(
              "() => (window.__duoraVozSonda?.pcs ?? []).some((p) => p.connectionState === 'connected' && p.signalingState === 'stable')",
              null,
              new Page.WaitForFunctionOptions().setTimeout(30_000));
      vozDesktop.botao("Ligar microfone").click();
      assertThat(vozDesktop.botao("Desligar microfone")).isVisible();

      AtomicReference<EstatisticasDeVoz> statsDesktop = new AtomicReference<>();
      await()
          .atMost(Duration.ofSeconds(25))
          .pollInterval(Duration.ofMillis(250))
          .untilAsserted(() -> {
            EstatisticasDeVoz atual = vozDesktop.estatisticas(Duration.ofMillis(600));
            assertThat(atual.localType()).isEqualTo("relay");
            assertThat(atual.remoteType()).isEqualTo("relay");
            assertThat(atual.segunda().packetsReceived())
                .isGreaterThan(atual.primeira().packetsReceived());
            assertThat(atual.segunda().bytesReceived())
                .isGreaterThan(atual.primeira().bytesReceived());
            statsDesktop.set(atual);
          });

      desktop.page().screenshot(new Page.ScreenshotOptions().setPath(desktopPng));
      EstatisticasDeVoz resumo = statsDesktop.get();
      Map<String, Object> cargaDesktop = new LinkedHashMap<>();
      cargaDesktop.put("relaySelecionado", true);
      cargaDesktop.put("localCandidateType", resumo.localType());
      cargaDesktop.put("remoteCandidateType", resumo.remoteType());
      cargaDesktop.put("relayProtocol", vozDesktop.protocoloRelay());
      cargaDesktop.put(
          "pacotesRecebidosDelta",
          resumo.segunda().packetsReceived() - resumo.primeira().packetsReceived());
      cargaDesktop.put(
          "bytesRecebidosDelta",
          resumo.segunda().bytesReceived() - resumo.primeira().bytesReceived());
      cargaDesktop.put(
          "energiaAudioDelta",
          Math.max(
              0.0, resumo.segunda().totalAudioEnergy() - resumo.primeira().totalAudioEnergy()));
      cargaDesktop.put("captura", desktopPng.toString());
      Files.writeString(
          desktopResumoTmp, json.writeValueAsString(cargaDesktop), StandardCharsets.UTF_8);
      Files.move(
          desktopResumoTmp,
          desktopResumo,
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);

      boolean concluiu = processo.waitFor(180, TimeUnit.SECONDS);
      assertThat(concluiu).as("voz-check.mjs deve concluir dentro de 180s").isTrue();
      assertThat(processo.exitValue()).as("código de saída do voz-check.mjs").isZero();
    } finally {
      if (processo.isAlive()) {
        processo.destroyForcibly();
      }
      removerTunnelAdb(adb, serial);
      Files.deleteIfExists(arquivoSessao);
      Files.deleteIfExists(desktopResumoTmp);
      Files.deleteIfExists(desktopResumo);
    }

    assertThat(Files.exists(relatorio)).isTrue();
    JsonNode arvore = json.readTree(Files.readString(relatorio, StandardCharsets.UTF_8));
    assertThat(arvore.path("ok").asBoolean()).isTrue();
    assertThat(arvore.path("papel").asString()).isEqualTo("destinatario");
    assertThat(arvore.path("android").path("relaySelecionado").asBoolean()).isTrue();
    assertThat(arvore.path("android").path("pacotesRecebidosDelta").asLong()).isPositive();
    assertThat(arvore.path("android").path("bytesRecebidosDelta").asLong()).isPositive();
    assertThat(arvore.path("android").path("energiaAudioDelta").asDouble()).isPositive();
    assertThat(arvore.path("desktop").path("relaySelecionado").asBoolean()).isTrue();
    assertThat(arvore.path("desktop").path("pacotesRecebidosDelta").asLong()).isPositive();
    assertThat(arvore.path("desktop").path("bytesRecebidosDelta").asLong()).isPositive();

    Path capturaAndroid = Path.of(arvore.path("capturas").path("android").asString());
    Path capturaDesktop = Path.of(arvore.path("capturas").path("desktop").asString());
    assertThat(Files.exists(capturaAndroid)).isTrue();
    assertThat(Files.size(capturaAndroid)).isPositive();
    assertThat(Files.exists(capturaDesktop)).isTrue();
    assertThat(Files.size(capturaDesktop)).isPositive();
  }

  private static String resolverAdb() throws Exception {
    String sdk = System.getenv("ANDROID_SDK_ROOT");
    if (sdk == null || sdk.isBlank()) {
      sdk = System.getenv("ANDROID_HOME");
    }
    if (sdk == null || sdk.isBlank()) {
      Process brew = new ProcessBuilder("brew", "--prefix").redirectErrorStream(true).start();
      String saida =
          new String(brew.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
      if (!brew.waitFor(10, TimeUnit.SECONDS) || brew.exitValue() != 0 || saida.isBlank()) {
        throw new IllegalStateException("defina ANDROID_SDK_ROOT para localizar adb");
      }
      sdk = saida + "/share/android-commandlinetools";
    }
    Path binario = Path.of(sdk, "platform-tools", "adb");
    if (!Files.isExecutable(binario)) {
      throw new IllegalStateException("adb não encontrado em " + binario);
    }
    return binario.toString();
  }

  private static void executarAdb(String adb, String serial, String... args) throws Exception {
    List<String> comando = new java.util.ArrayList<>();
    comando.add(adb);
    comando.add("-s");
    comando.add(serial);
    comando.addAll(List.of(args));
    Process p = new ProcessBuilder(comando).redirectErrorStream(true).start();
    String saida = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    if (!p.waitFor(15, TimeUnit.SECONDS) || p.exitValue() != 0) {
      throw new IllegalStateException("adb falhou (" + String.join(" ", args) + "): " + saida);
    }
  }

  private static void removerTunnelAdb(String adb, String serial) {
    try {
      Process p =
          new ProcessBuilder(adb, "-s", serial, "reverse", "--remove", "tcp:" + PORTA_TURN)
              .redirectErrorStream(true)
              .start();
      p.waitFor(10, TimeUnit.SECONDS);
    } catch (Exception ignored) {
    }
  }
}
