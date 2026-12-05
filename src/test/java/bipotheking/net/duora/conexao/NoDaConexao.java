package bipotheking.net.duora.conexao;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Um processo Java próprio e seu cliente HTTP; não compartilha beans com outro nó. */
final class NoDaConexao implements AutoCloseable {
  private final Process processo;
  private final CanalPrivadoDeAvisos controle;
  private final int porta;
  private final String esquema;
  private final int versaoDoPostgres;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private final JsonMapper json = JsonMapper.builder().build();

  NoDaConexao(Process processo, Path pronto) throws IOException, InterruptedException {
    this.processo = processo;
    this.controle = new CanalPrivadoDeAvisos(processo, pronto.getParent());
    long prazo = System.nanoTime() + Duration.ofSeconds(60).toNanos();
    while (!Files.exists(pronto)) {
      if (!processo.isAlive())
        throw new IllegalStateException(
            "Nó de conexão encerrou durante o boot: exit=" + processo.exitValue());
      if (System.nanoTime() >= prazo)
        throw new IllegalStateException("Nó de conexão não ficou pronto em 60 segundos");
      TimeUnit.MILLISECONDS.sleep(50);
    }
    Properties estado = new Properties();
    try (var entrada = Files.newInputStream(pronto)) {
      estado.load(entrada);
    }
    if (Long.parseLong(estado.getProperty("pid")) != processo.pid())
      throw new IllegalStateException("PID da JVM não corresponde ao processo lançado");
    this.porta = Integer.parseInt(estado.getProperty("porta"));
    this.esquema = estado.getProperty("esquema");
    this.versaoDoPostgres = Integer.parseInt(estado.getProperty("postgres"));
  }

  long pid() {
    return processo.pid();
  }

  int porta() {
    return porta;
  }

  String esquema() {
    return esquema;
  }

  int versaoDoPostgres() {
    return versaoDoPostgres;
  }

  URI uri(String caminho) {
    return URI.create("http://127.0.0.1:" + porta + caminho);
  }

  Resposta pedir(String metodo, String caminho, String cookie, @Nullable Object corpo)
      throws IOException, InterruptedException {
    return pedir(metodo, caminho, cookie, corpo, Map.of());
  }

  Resposta pedir(
      String metodo,
      String caminho,
      String cookie,
      @Nullable Object corpo,
      Map<String, String> extras)
      throws IOException, InterruptedException {
    HttpRequest.Builder pedido =
        HttpRequest.newBuilder(uri(caminho))
            .timeout(Duration.ofSeconds(20))
            .header("Origin", uri("").toString())
            .header("Sec-Fetch-Site", "same-origin");
    if (!cookie.isEmpty()) pedido.header("Cookie", cookie);
    if (!metodo.equals("GET")) pedido.header("X-Duora", "1");
    extras.forEach(pedido::setHeader);
    if (corpo == null) pedido.method(metodo, HttpRequest.BodyPublishers.noBody());
    else
      pedido
          .header("Content-Type", "application/json")
          .method(metodo, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(corpo)));
    HttpResponse<String> resposta = http.send(pedido.build(), HttpResponse.BodyHandlers.ofString());
    return new Resposta(resposta.statusCode(), resposta.body(), resposta.headers());
  }

  final class Resposta {
    private final int codigo;
    private final String corpo;
    private final HttpHeaders cabecalhos;

    Resposta(int codigo, String corpo, HttpHeaders cabecalhos) {
      this.codigo = codigo;
      this.corpo = corpo;
      this.cabecalhos = cabecalhos;
    }

    int codigo() {
      return codigo;
    }

    JsonNode json() {
      return json.readTree(corpo);
    }

    String cabecalho(String nome) {
      return cabecalhos.firstValue(nome).orElseThrow();
    }
  }

  JsonNode controlar(String operacao, Map<String, ?> argumentos)
      throws IOException, InterruptedException {
    return controle.executar(operacao, argumentos);
  }

  @Override
  public void close() {
    http.shutdownNow();
    processo.destroy();
    try {
      if (!processo.waitFor(20, TimeUnit.SECONDS)) {
        processo.destroyForcibly();
        if (!processo.waitFor(10, TimeUnit.SECONDS))
          throw new IllegalStateException(
              "Processo próprio não encerrou; schema deve ser preservado");
      }
    } catch (InterruptedException erro) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Encerramento da JVM interrompido; preservar schema", erro);
    }
  }
}
