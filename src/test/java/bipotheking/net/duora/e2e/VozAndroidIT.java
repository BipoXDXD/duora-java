package bipotheking.net.duora.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.ComAudioSimulado;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;

/**
 * Integração local contra emulador Android real: executada explicitamente via {@code -Pe2e
 * -Dit.test=VozAndroidIT -Dandroid=true}, invocando {@code scripts/android/voz-check.mjs}.
 */
@ComAudioSimulado
@Import(ConexoesDeTeste.class)
class VozAndroidIT extends ContaE2eBase {

  @Value("${local.server.port}")
  private int porta;

  @Autowired private ConexoesDeTeste conexoes;

  @TempDir Path temporarios;

  @Test
  void chamadaEntreDesktopEEmuladorAndroidViaRelay(Participantes participantes) throws Exception {
    if (!"true".equals(System.getProperty("android"))) {
      throw new IllegalStateException("VozAndroidIT exige -Dandroid=true");
    }
    Path script = Path.of("scripts/android/voz-check.mjs");
    assertThat(Files.exists(script)).as("script Android em %s", script).isTrue();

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
    String jsonSessao =
        """
        {"cookie":"%s","conexao":"%s"}
        """
            .formatted(cenario.bia().cookie(), cenario.conexao());
    Files.writeString(arquivoSessao, jsonSessao, StandardCharsets.UTF_8);

    vozDesktop.botao("Ligar por voz").click();

    Process processo =
        new ProcessBuilder(
                List.of(
                    "frontend/node/node",
                    script.toString(),
                    "--porta",
                    Integer.toString(porta),
                    "--conexao",
                    cenario.conexao().toString(),
                    "--sessao-arquivo",
                    arquivoSessao.toAbsolutePath().toString()))
            .inheritIO()
            .start();
    try {
      boolean concluiu = processo.waitFor(180, TimeUnit.SECONDS);
      assertThat(concluiu).as("voz-check.mjs deve concluir dentro de 180s").isTrue();
      assertThat(processo.exitValue()).as("código de saída do voz-check.mjs").isZero();
    } finally {
      if (processo.isAlive()) {
        processo.destroyForcibly();
      }
      Files.deleteIfExists(arquivoSessao);
    }

    Path relatorio = Path.of("target/android/voz-relatorio.json");
    assertThat(Files.exists(relatorio)).isTrue();
  }
}
