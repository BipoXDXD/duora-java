package bipotheking.net.duora.conexao;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Lê SSE pela rede sem acessar serviços/beans da JVM servidora. */
final class SseDaConexao implements AutoCloseable {
  private final HttpClient http = HttpClient.newHttpClient();
  private final Stream<String> linhas;
  private final BlockingQueue<Envelope> recebidos = new LinkedBlockingQueue<>();
  private final AtomicBoolean fechado = new AtomicBoolean();
  private volatile @Nullable RuntimeException falha;
  private volatile boolean terminou;

  SseDaConexao(URI uri, String cookie) throws IOException, InterruptedException {
    try {
      var resposta =
          http.send(
              HttpRequest.newBuilder(uri)
                  .header("Accept", "text/event-stream")
                  .header("Cookie", cookie)
                  .timeout(Duration.ofSeconds(20))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofLines());
      if (resposta.statusCode() != 200) {
        resposta.body().close();
        throw new IllegalStateException("SSE recusado: status=" + resposta.statusCode());
      }
      linhas = resposta.body();
      Thread.ofVirtual().name("conexao-sse-real").start(this::ler);
    } catch (IOException | InterruptedException | RuntimeException | Error erro) {
      http.shutdownNow();
      throw erro;
    }
  }

  JsonNode evento(String nome) throws InterruptedException {
    long limite = System.nanoTime() + Duration.ofSeconds(15).toNanos();
    while (System.nanoTime() < limite) {
      Envelope envelope = recebidos.poll(50, TimeUnit.MILLISECONDS);
      if (falha != null) throw new AssertionError("Leitura SSE falhou", falha);
      if (envelope != null && envelope.nome().equals(nome))
        return JsonMapper.builder().build().readTree(envelope.dados());
      if (terminou && recebidos.isEmpty())
        throw new AssertionError("SSE encerrou antes do evento esperado");
    }
    throw new AssertionError("SSE não entregou o evento esperado em 15 segundos");
  }

  private void ler() {
    try {
      List<String> bloco = new ArrayList<>();
      linhas.forEach(linha -> {
        if (!linha.isEmpty()) {
          bloco.add(linha);
          return;
        }
        String nome = "";
        StringBuilder dados = new StringBuilder();
        for (String campo : bloco) {
          if (campo.startsWith("event:")) nome = campo.substring(6).stripLeading();
          if (campo.startsWith("data:")) {
            if (!dados.isEmpty()) dados.append('\n');
            dados.append(campo.substring(5).stripLeading());
          }
        }
        if (!nome.isEmpty()) recebidos.add(new Envelope(nome, dados.toString()));
        bloco.clear();
      });
    } catch (RuntimeException erro) {
      if (!fechado.get()) falha = erro;
    } finally {
      terminou = true;
    }
  }

  private record Envelope(String nome, String dados) {
    @Override
    public String toString() {
      return "Envelope[nome=" + nome + "]";
    }
  }

  @Override
  public void close() {
    fechado.set(true);
    try {
      http.shutdownNow();
    } finally {
      linhas.close();
    }
  }
}
