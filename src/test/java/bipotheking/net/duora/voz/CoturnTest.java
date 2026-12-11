package bipotheking.net.duora.voz;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

/** Autenticação real em allocations novas, sem material de autenticação em argv ou diagnóstico. */
class CoturnTest {
  private Etapa etapa = Etapa.PREPARACAO;
  private String operacao = "fixture";

  private enum Etapa {
    PREPARACAO,
    DESAFIO,
    AUTENTICADA
  }

  private enum EtapaPreparacao {
    REDE,
    CONFIGURACAO,
    COMPOSE_UP,
    CONTAINER_INATIVO,
    PRONTIDAO_UDP,
    PRONTIDAO_TCP,
    REALM_INVALIDO,
    CONCLUIDA
  }

  @TempDir(cleanup = CleanupMode.ON_SUCCESS)
  Path temporarios;

  @Test
  @Timeout(180)
  void coturnRealRecusaSenhaErradaEVencida() {
    try (CoturnLocal turn = new CoturnLocal(temporarios)) {
      CredenciaisTurn emissor =
          new CoturnRestAdapter(
              new ConfiguracaoTurn(
                  ConfiguracaoTurn.Provedor.COTURN,
                  false,
                  List.of("turn:127.0.0.1:3478?transport=udp"),
                  turn.segredo,
                  null));
      for (String transporte : List.of("udp", "tcp")) {
        Instant instanteDaFixture = Instant.now();
        IceServers valida = emissor.gerar(UUID.randomUUID(), UUID.randomUUID(), instanteDaFixture);
        assertEquals(0, alocar(transporte, "VALIDA_ANTES", valida));
        IceServers incorreta =
            new IceServers(valida.urls(), valida.username(), valida.credential() + "x", 600);
        assertEquals(401, alocar(transporte, "SENHA_INCORRETA", incorreta));
        IceServers vencida =
            emissor.gerar(
                UUID.randomUUID(), UUID.randomUUID(), instanteDaFixture.minusSeconds(660));
        assertEquals(401, alocar(transporte, "VENCIDA", vencida));
        assertEquals(
            0,
            alocar(
                transporte,
                "VALIDA_DEPOIS",
                emissor.gerar(UUID.randomUUID(), UUID.randomUUID(), Instant.now())));
      }
    } catch (PreparacaoFalhou falha) {
      throw new AssertionError(
          "Prova TURN real falhou [" + operacao + "/" + etapa + "/" + falha.getMessage() + "]");
    } catch (Throwable falha) {
      // Mensagens de bibliotecas/processos podem carregar argumentos ou payloads privados.
      throw new AssertionError(
          "Prova TURN real falhou ["
              + operacao
              + "/"
              + etapa
              + "]: "
              + falha.getClass().getSimpleName());
    }
  }

  @Test
  void composeNormalNaoAtivaTurn() throws Exception {
    Resultado normal = executar(List.of("docker", "compose", "config", "--services"), 30);
    assertEquals(0, normal.codigo());
    assertFalse(normal.saida().lines().anyMatch("coturn"::equals));
    Resultado voz =
        executar(List.of("docker", "compose", "--profile", "voz", "config", "--services"), 30);
    assertEquals(0, voz.codigo());
    assertTrue(voz.saida().lines().anyMatch("coturn"::equals));
  }

  private int alocar(String transporte, String caso, IceServers credencial) throws Exception {
    operacao = transporte + "_" + caso;
    etapa = Etapa.DESAFIO;
    try (Conexao conexao = new Conexao(transporte)) {
      byte[] desafio = conexao.trocar(pedido(null, null, null));
      exigir(codigo(desafio) == 401);
      byte[] realm = atributo(desafio, 0x0014), nonce = atributo(desafio, 0x0015);
      exigir(realm != null && nonce != null);
      etapa = Etapa.AUTENTICADA;
      byte[] resposta = conexao.trocar(pedido(credencial, realm, nonce));
      return Short.toUnsignedInt(ByteBuffer.wrap(resposta).getShort()) == 0x0103
          ? 0
          : codigo(resposta);
    }
  }

  private static byte[] pedido(IceServers credencial, byte[] realm, byte[] nonce) throws Exception {
    ByteArrayOutputStream atributos = new ByteArrayOutputStream();
    atributo(atributos, 0x0019, new byte[] {17, 0, 0, 0});
    if (credencial != null) {
      atributo(atributos, 0x0006, credencial.username().getBytes(StandardCharsets.UTF_8));
      atributo(atributos, 0x0014, realm);
      atributo(atributos, 0x0015, nonce);
    }
    byte[] corpo = atributos.toByteArray(), transacao = new byte[12];
    new SecureRandom().nextBytes(transacao);
    byte[] cabecalho =
        ByteBuffer.allocate(20)
            .putShort((short) 0x0003)
            .putShort((short) (corpo.length + (credencial == null ? 0 : 24)))
            .putInt(0x2112A442)
            .put(transacao)
            .array();
    ByteArrayOutputStream mensagem = new ByteArrayOutputStream();
    mensagem.write(cabecalho);
    mensagem.write(corpo);
    if (credencial != null) {
      byte[] chave =
          MessageDigest.getInstance("MD5")
              .digest(
                  (credencial.username()
                          + ":"
                          + new String(realm, StandardCharsets.UTF_8)
                          + ":"
                          + credencial.credential())
                      .getBytes(StandardCharsets.UTF_8));
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(chave, "HmacSHA1"));
      atributo(mensagem, 0x0008, mac.doFinal(mensagem.toByteArray()));
    }
    return mensagem.toByteArray();
  }

  private static void atributo(ByteArrayOutputStream out, int tipo, byte[] valor)
      throws IOException {
    out.write(ByteBuffer.allocate(4).putShort((short) tipo).putShort((short) valor.length).array());
    out.write(valor);
    out.write(new byte[(4 - valor.length % 4) % 4]);
  }

  private static byte[] atributo(byte[] mensagem, int tipo) {
    exigir(mensagem.length >= 20);
    int limite =
        Math.min(
            mensagem.length, 20 + Short.toUnsignedInt(ByteBuffer.wrap(mensagem, 2, 2).getShort()));
    for (int i = 20; i + 4 <= limite; ) {
      int atual = Short.toUnsignedInt(ByteBuffer.wrap(mensagem, i, 2).getShort());
      int tamanho = Short.toUnsignedInt(ByteBuffer.wrap(mensagem, i + 2, 2).getShort());
      exigir(i + 4 + tamanho <= limite);
      if (atual == tipo) return Arrays.copyOfRange(mensagem, i + 4, i + 4 + tamanho);
      i += 4 + tamanho + (4 - tamanho % 4) % 4;
    }
    return null;
  }

  private static int codigo(byte[] mensagem) {
    byte[] erro = atributo(mensagem, 0x0009);
    exigir(erro != null && erro.length >= 4);
    return (erro[2] & 7) * 100 + (erro[3] & 255);
  }

  private static final class PreparacaoFalhou extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    PreparacaoFalhou(EtapaPreparacao etapaPreparacao, Integer codigoSaidaContainer) {
      super(
          etapaPreparacao.name()
              + (codigoSaidaContainer != null ? "/exit=" + codigoSaidaContainer : ""));
    }
  }

  private static void exigir(boolean condicao) {
    if (!condicao) throw new IllegalStateException("Resposta da fixture fora do contrato");
  }

  private static final class Conexao implements AutoCloseable {
    private DatagramSocket udp;
    private Socket tcp;

    Conexao(String transporte) throws IOException {
      this(transporte, 5000);
    }

    Conexao(String transporte, int prazoMillis) throws IOException {
      if (transporte.equals("udp")) {
        udp = new DatagramSocket();
        udp.setSoTimeout(prazoMillis);
      } else {
        tcp = new Socket();
        tcp.connect(new InetSocketAddress("127.0.0.1", 3478), prazoMillis);
        tcp.setSoTimeout(prazoMillis);
      }
    }

    byte[] trocar(byte[] pedido) throws IOException {
      if (udp != null) {
        udp.send(
            new DatagramPacket(pedido, pedido.length, InetAddress.getByName("127.0.0.1"), 3478));
        byte[] buffer = new byte[4096];
        DatagramPacket resposta = new DatagramPacket(buffer, buffer.length);
        udp.receive(resposta);
        return Arrays.copyOf(buffer, resposta.getLength());
      }
      tcp.getOutputStream().write(pedido);
      tcp.getOutputStream().flush();
      byte[] cabecalho = tcp.getInputStream().readNBytes(20);
      if (cabecalho.length != 20) {
        throw new EOFException("Cabeçalho STUN truncado");
      }
      int tamanho = Short.toUnsignedInt(ByteBuffer.wrap(cabecalho, 2, 2).getShort());
      byte[] corpo = tcp.getInputStream().readNBytes(tamanho);
      if (corpo.length != tamanho) {
        throw new EOFException("Corpo STUN truncado");
      }
      ByteArrayOutputStream resposta = new ByteArrayOutputStream();
      resposta.write(cabecalho);
      resposta.write(corpo);
      return resposta.toByteArray();
    }

    @Override
    public void close() throws IOException {
      if (udp != null) udp.close();
      if (tcp != null) tcp.close();
    }
  }

  private static final class CoturnLocal implements AutoCloseable {
    private static final String IMAGEM = "coturn/coturn:4.19.2-r0";
    private final String id = UUID.randomUUID().toString();
    private final String nome = "duora-turn-teste-" + id;
    private final String rede = nome + "-rede";
    private final String segredo;
    private final Path diretorio;
    private boolean redeCriada;
    private boolean containerCriado;
    private Map<String, String> ambiente = Map.of();
    private Path override;
    private EtapaPreparacao etapaPreparacao = EtapaPreparacao.REDE;
    private Integer codigoSaidaContainer;

    CoturnLocal(Path raiz) throws Exception {
      byte[] entropia = new byte[32];
      new SecureRandom().nextBytes(entropia);
      segredo = Base64.getUrlEncoder().withoutPadding().encodeToString(entropia);
      diretorio =
          Files.createTempDirectory(
              raiz,
              "turn-privado-",
              PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
      try {
        if (executar(List.of("docker", "image", "inspect", IMAGEM), 15).codigo() != 0)
          docker("pull", IMAGEM);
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
                  60);
          if (criacao.codigo() == 0) {
            redeCriada = true;
            endereco = "172.30." + octeto + ".2";
            break;
          }
        }
        exigir(redeCriada && endereco != null);
        etapaPreparacao = EtapaPreparacao.CONFIGURACAO;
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
        exigir(
            Files.getPosixFilePermissions(arquivo)
                .equals(PosixFilePermissions.fromString("rw-------")));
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
        etapaPreparacao = EtapaPreparacao.COMPOSE_UP;
        containerCriado = true;
        compose("up", "--detach", "--no-deps", "coturn");
        long limite = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        boolean pronto = false;
        while (System.nanoTime() < limite) {
          Integer saidaInativa = inspecionarSaidaSeInativo();
          if (saidaInativa != null) {
            etapaPreparacao = EtapaPreparacao.CONTAINER_INATIVO;
            codigoSaidaContainer = saidaInativa;
            exigir(false);
          }
          try {
            for (String transporte : List.of("udp", "tcp")) {
              etapaPreparacao =
                  transporte.equals("udp")
                      ? EtapaPreparacao.PRONTIDAO_UDP
                      : EtapaPreparacao.PRONTIDAO_TCP;
              try (Conexao conexao = new Conexao(transporte, 300)) {
                byte[] desafio = conexao.trocar(pedido(null, null, null));
                exigir(codigo(desafio) == 401);
                if (!Arrays.equals(
                    atributo(desafio, 0x0014),
                    "duora-local.invalid".getBytes(StandardCharsets.UTF_8))) {
                  etapaPreparacao = EtapaPreparacao.REALM_INVALIDO;
                  exigir(false);
                }
              }
            }
            etapaPreparacao = EtapaPreparacao.CONCLUIDA;
            pronto = true;
            break;
          } catch (IOException indisponivel) {
            Thread.sleep(100);
          }
        }
        exigir(pronto);
      } catch (Throwable falha) {
        close();
        throw new PreparacaoFalhou(etapaPreparacao, codigoSaidaContainer);
      }
    }

    private Integer inspecionarSaidaSeInativo() throws Exception {
      Resultado atual = compose("ps", "--all", "--quiet", "coturn");
      String containerId = atual.saida().strip();
      if (containerId.isEmpty()) {
        return -1;
      }
      Resultado estado =
          executar(
              List.of(
                  "docker",
                  "inspect",
                  containerId,
                  "--format",
                  "{{.State.Running}} {{.State.ExitCode}}"),
              15);
      if (estado.codigo() != 0) {
        return -1;
      }
      String[] partes = estado.saida().strip().split("\\s+");
      boolean emExecucao = partes.length >= 1 && "true".equals(partes[0]);
      if (emExecucao) {
        return null;
      }
      return partes.length >= 2 ? Integer.parseInt(partes[1]) : -1;
    }

    private Resultado docker(String... argumentos) throws Exception {
      List<String> comando = new ArrayList<>();
      comando.add("docker");
      comando.addAll(List.of(argumentos));
      Resultado resultado = executar(comando, 60);
      exigir(resultado.codigo() == 0);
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
      exigir(resultado.codigo() == 0);
      return resultado;
    }

    @Override
    public void close() {
      try {
        if (containerCriado) {
          Resultado atual = compose("ps", "--all", "--quiet", "coturn");
          if (!atual.saida().isBlank()) {
            Resultado dono =
                executar(
                    List.of(
                        "docker",
                        "inspect",
                        atual.saida().strip(),
                        "--format",
                        "{{index .Config.Labels \"duora.voz.teste\"}}"),
                    15);
            exigir(dono.codigo() == 0 && id.equals(dono.saida().strip()));
          }
          compose("down", "--remove-orphans");
        }
        if (redeCriada) docker("network", "rm", rede);
        Files.deleteIfExists(diretorio.resolve("turnserver.conf"));
        Files.deleteIfExists(diretorio.resolve("fixture-compose.yaml"));
        Files.deleteIfExists(diretorio);
      } catch (InterruptedException interrompida) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Limpeza da fixture TURN interrompida");
      } catch (Exception falha) {
        // Mantém o arquivo privado se um consumidor próprio não pôde ser encerrado.
        throw new IllegalStateException("Limpeza da fixture TURN não foi concluída");
      }
    }
  }

  private static Resultado executar(List<String> comando, int segundos) throws Exception {
    return executar(comando, segundos, Map.of("COMPOSE_PROFILES", ""));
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
        throw new IllegalStateException("Comando próprio da fixture excedeu o prazo");
      }
      return new Resultado(processo.exitValue(), saida.get(5, TimeUnit.SECONDS));
    }
  }

  private record Resultado(int codigo, String saida) {
    @Override
    public String toString() {
      return "Resultado[saída omitida]";
    }
  }
}
