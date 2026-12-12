package bipotheking.net.duora.e2e;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Subprocesso endurecido de {@code coturn/coturn:4.19.2-r0} isolado em arquivo 0600 privado. */
public final class CoturnRelayLocal implements AutoCloseable {
  private static final String IMAGEM = "coturn/coturn:4.19.2-r0";
  private final String id = UUID.randomUUID().toString();
  private final String nome = "duora-turn-e2e-" + id;
  private final String rede = nome + "-rede";
  private final String segredo;
  private final Path diretorio;
  private final Path override;
  private final Map<String, String> ambiente;
  private boolean redeCriada;
  private boolean containerCriado;

  public CoturnRelayLocal() throws Exception {
    byte[] entropia = new byte[32];
    new SecureRandom().nextBytes(entropia);
    segredo = Base64.getUrlEncoder().withoutPadding().encodeToString(entropia);
    diretorio =
        Files.createTempDirectory(
            "turn-e2e-privado-",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    try {
      if (executar(List.of("docker", "image", "inspect", IMAGEM), 15, Map.of()).codigo() != 0) {
        docker("pull", IMAGEM);
      }
      String endereco = null;
      int inicio = new SecureRandom().nextInt(151);
      for (int tentativa = 0; tentativa < 32; tentativa++) {
        int octeto = 100 + ((inicio + tentativa) % 151);
        Resultado criacao =
            executar(
                List.of(
                    "docker",
                    "network",
                    "create",
                    "--label",
                    "duora.voz.teste=" + id,
                    "--subnet",
                    "172.30." + octeto + ".0/28",
                    rede),
                60,
                Map.of("COMPOSE_PROFILES", ""));
        if (criacao.codigo() == 0) {
          redeCriada = true;
          endereco = "172.30." + octeto + ".2";
          break;
        }
      }
      if (!redeCriada || endereco == null) {
        throw new IllegalStateException("Falha ao criar rede isolada para Coturn E2E");
      }
      String configuracao =
          Files.readString(Path.of("infra/coturn/turnserver.conf"))
              + "\nrelay-ip="
              + endereco
              + "\nexternal-ip=127.0.0.1/"
              + endereco
              + "\nallow-loopback-peers\nallowed-peer-ip="
              + endereco
              + "\nallowed-peer-ip=127.0.0.1\nstatic-auth-secret="
              + segredo
              + "\n";
      Path arquivo = diretorio.resolve("turnserver.conf");
      Files.createFile(
          arquivo,
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
      Files.writeString(arquivo, configuracao);
      String usuario =
          Files.getAttribute(diretorio, "unix:uid")
              + ":"
              + Files.getAttribute(diretorio, "unix:gid");
      ambiente =
          Map.of(
              "DUORA_TURN_CONFIG_ARQUIVO", arquivo.toString(),
              "DUORA_TURN_UID", usuario.substring(0, usuario.indexOf(':')),
              "DUORA_TURN_GID", usuario.substring(usuario.indexOf(':') + 1),
              "COMPOSE_PROFILES", "");
      override = diretorio.resolve("fixture-compose.yaml");
      Files.createFile(
          override,
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
      Files.writeString(
          override,
          "services:\n  coturn:\n    labels:\n      duora.voz.teste: "
              + id
              + "\n    networks:\n      default:\n        ipv4_address: "
              + endereco
              + "\nnetworks:\n  default:\n    name: "
              + rede
              + "\n    external: true\n");
      containerCriado = true;
      compose("up", "--detach", "--no-deps", "coturn");
      long limite = System.nanoTime() + Duration.ofSeconds(15).toNanos();
      boolean pronto = false;
      while (System.nanoTime() < limite) {
        try (Socket tcp = new Socket()) {
          tcp.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 3478), 300);
          pronto = true;
          break;
        } catch (IOException indisponivel) {
          Thread.sleep(100);
        }
      }
      if (!pronto) {
        throw new IllegalStateException("Coturn não respondeu na porta 3478 em 15s");
      }
    } catch (Throwable falha) {
      close();
      if (falha instanceof Exception ex) {
        throw ex;
      }
      throw new IllegalStateException("Falha ao subir Coturn E2E", falha);
    }
  }

  public String segredo() {
    return segredo;
  }

  private Resultado docker(String... argumentos) throws Exception {
    List<String> comando = new ArrayList<>();
    comando.add("docker");
    comando.addAll(List.of(argumentos));
    Resultado resultado = executar(comando, 60, Map.of("COMPOSE_PROFILES", ""));
    if (resultado.codigo() != 0) {
      throw new IllegalStateException(
          "Comando docker falhou com código "
              + resultado.codigo()
              + ": "
              + resultado.saida().strip());
    }
    return resultado;
  }

  private Resultado compose(String... argumentos) throws Exception {
    List<String> comando =
        new ArrayList<>(
            List.of(
                "docker",
                "compose",
                "--project-name",
                nome,
                "-f",
                "compose.yaml",
                "-f",
                override.toString(),
                "--profile",
                "voz"));
    comando.addAll(List.of(argumentos));
    Resultado resultado = executar(comando, 60, ambiente);
    if (resultado.codigo() != 0) {
      throw new IllegalStateException(
          "docker compose falhou com código "
              + resultado.codigo()
              + ": "
              + resultado.saida().strip());
    }
    return resultado;
  }

  @Override
  public void close() {
    try {
      if (containerCriado) {
        compose("down", "--remove-orphans");
      }
      if (redeCriada) {
        docker("network", "rm", rede);
      }
      Files.deleteIfExists(diretorio.resolve("turnserver.conf"));
      Files.deleteIfExists(diretorio.resolve("fixture-compose.yaml"));
      Files.deleteIfExists(diretorio);
    } catch (Exception ignored) {
    }
  }

  private static Resultado executar(
      List<String> comando, int segundos, Map<String, String> ambiente) throws Exception {
    ProcessBuilder builder = new ProcessBuilder(comando).redirectErrorStream(true);
    builder.environment().putAll(ambiente);
    Process processo = builder.start();
    try (var leitores = Executors.newVirtualThreadPerTaskExecutor()) {
      var saida =
          leitores.submit(
              () -> new String(processo.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
      if (!processo.waitFor(segundos, TimeUnit.SECONDS)) {
        processo.destroyForcibly();
        throw new IllegalStateException("Comando docker excedeu o prazo");
      }
      return new Resultado(processo.exitValue(), saida.get(5, TimeUnit.SECONDS));
    }
  }

  private record Resultado(int codigo, String saida) {}
}
