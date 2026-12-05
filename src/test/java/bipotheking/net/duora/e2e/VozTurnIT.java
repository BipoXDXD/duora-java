package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.ComAudioSimulado;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.e2e.VozPagina.EstatisticasDeVoz;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Força política {@code relay} contra servidor {@code coturn/coturn:4.19.2-r0} real com credencial
 * emitida por {@code /api/voz/chamadas/{id}/credenciais} e valida par selecionado {@code relay} e
 * energia/bytes crescentes.
 */
@ComAudioSimulado
@Import(ConexoesDeTeste.class)
class VozTurnIT extends ContaE2eBase {

  private static final Object LOCK = new Object();
  private static volatile @Nullable CoturnRelayLocal coturn;

  @Autowired private ConexoesDeTeste conexoes;

  @DynamicPropertySource
  static void registrarTurn(DynamicPropertyRegistry registry) throws Exception {
    CoturnRelayLocal ativo = garantirCoturn();
    registry.add("duora.turn.habilitado", () -> true);
    registry.add("duora.turn.urls", () -> "turn:127.0.0.1:3478?transport=udp");
    registry.add("duora.turn.segredo", () -> ativo.segredo);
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
  void chamadaWebRtcPassaPorRelayRealComCredenciaisNoStore(Participantes participantes) {
    var cenario = conexoes.criar();
    List<String> cabecalhosCredenciais = new CopyOnWriteArrayList<>();
    List<String> corposCredenciais = new CopyOnWriteArrayList<>();

    TerracoPagina tabAna =
        Contas.comConta(participantes.novo(VozPagina.sondas(true, false)), cenario.ana(), raiz());
    participantes.permitirMicrofone(tabAna);
    TerracoPagina tabBia =
        Contas.comConta(participantes.novo(VozPagina.sondas(true, false)), cenario.bia(), raiz());
    participantes.permitirMicrofone(tabBia);

    tabAna
        .page()
        .onResponse(resposta -> {
          if (resposta.url().endsWith("/credenciais")) {
            cabecalhosCredenciais.add(resposta.headerValue(HttpHeaders.CACHE_CONTROL));
            corposCredenciais.add(resposta.text());
          }
        });

    new ConexoesPagina(tabAna).abrirConversa(raiz(), cenario.conexao());
    new ConexoesPagina(tabBia).abrirConversa(raiz(), cenario.conexao());
    VozPagina vozAna = new VozPagina(tabAna);
    VozPagina vozBia = new VozPagina(tabBia);

    vozAna.botao("Ligar por voz").click();
    assertThat(vozBia.botao("Aceitar")).isVisible();
    vozBia.botao("Aceitar").click();
    assertThat(vozAna.botao("Ligar microfone")).isVisible();
    assertThat(vozBia.botao("Ligar microfone")).isVisible();
    vozAna.aguardarTransporte();
    vozBia.aguardarTransporte();

    vozAna.botao("Ligar microfone").click();
    vozBia.botao("Ligar microfone").click();
    assertThat(vozAna.botao("Desligar microfone")).isVisible();
    assertThat(vozBia.botao("Desligar microfone")).isVisible();

    assertThat(cabecalhosCredenciais).isNotEmpty().allMatch("no-store"::equals);
    assertThat(corposCredenciais).isNotEmpty().allMatch(c -> c.contains("turn:127.0.0.1:3478"));

    AtomicReference<EstatisticasDeVoz> statsBia = new AtomicReference<>();
    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(400))
        .untilAsserted(() -> {
          EstatisticasDeVoz atual = vozBia.estatisticas(Duration.ofMillis(900));
          assertThat(atual.localType()).isEqualTo("relay");
          assertThat(atual.remoteType()).isEqualTo("relay");
          assertThat(atual.segunda().packetsReceived())
              .isGreaterThan(atual.primeira().packetsReceived());
          assertThat(atual.segunda().bytesReceived())
              .isGreaterThan(atual.primeira().bytesReceived());
          assertThat(atual.segunda().totalAudioEnergy())
              .isGreaterThan(atual.primeira().totalAudioEnergy());
          statsBia.set(atual);
        });
    assertThat(statsBia.get().selectedPairId()).isNotBlank();

    await()
        .atMost(Duration.ofSeconds(10))
        .pollInterval(Duration.ofMillis(400))
        .untilAsserted(() -> {
          EstatisticasDeVoz atual = vozAna.estatisticas(Duration.ofMillis(900));
          assertThat(atual.localType()).isEqualTo("relay");
          assertThat(atual.remoteType()).isEqualTo("relay");
          assertThat(atual.segunda().packetsReceived())
              .isGreaterThan(atual.primeira().packetsReceived());
          assertThat(atual.segunda().bytesReceived())
              .isGreaterThan(atual.primeira().bytesReceived());
        });

    vozAna.botao("Encerrar").click();
  }

  /** Subprocesso endurecido de {@code coturn/coturn:4.19.2-r0} isolado em arquivo 0600 privado. */
  private static final class CoturnRelayLocal implements AutoCloseable {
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

    CoturnRelayLocal() throws Exception {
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
        docker("network", "create", "--label", "duora.voz.teste=" + id, rede);
        redeCriada = true;
        String subnet =
            docker("network", "inspect", rede, "--format", "{{(index .IPAM.Config 0).Subnet}}")
                .saida()
                .strip();
        String[] ip = subnet.substring(0, subnet.indexOf('/')).split("\\.");
        String endereco = ip[0] + "." + ip[1] + "." + ip[2] + ".2";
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

    private Resultado docker(String... argumentos) throws Exception {
      List<String> comando = new ArrayList<>();
      comando.add("docker");
      comando.addAll(List.of(argumentos));
      Resultado resultado = executar(comando, 60, Map.of("COMPOSE_PROFILES", ""));
      if (resultado.codigo() != 0) {
        throw new IllegalStateException("Comando docker falhou com código " + resultado.codigo());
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
        throw new IllegalStateException("docker compose falhou com código " + resultado.codigo());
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
}
