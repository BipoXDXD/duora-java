package bipotheking.net.duora.conexao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cliente do controle test-only. A futura NoDaConexao.controlar delega aqui. */
final class CanalPrivadoDeAvisos {
  private final Process processo;
  private final Path diretorio;
  private final JsonMapper json = JsonMapper.builder().build();

  CanalPrivadoDeAvisos(Process processo, Path diretorio) {
    this.processo = processo;
    this.diretorio = diretorio;
  }

  synchronized JsonNode executar(String operacao, Map<String, ?> argumentos)
      throws IOException, InterruptedException {
    UUID id = UUID.randomUUID();
    Path resposta = diretorio.resolve("controle-" + id + ".properties");
    try (var watcher = FileSystems.getDefault().newWatchService()) {
      diretorio.register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
      byte[] linha =
          (json.writeValueAsString(Map.of("id", id, "operacao", operacao, "args", argumentos))
                  + "\n")
              .getBytes(StandardCharsets.UTF_8);
      processo.getOutputStream().write(linha);
      processo.getOutputStream().flush();
      long limite = System.nanoTime() + Duration.ofSeconds(20).toNanos();
      while (!Files.exists(resposta)) {
        if (!processo.isAlive())
          throw new IllegalStateException("Nó próprio encerrou durante comando de teste");
        long restante = limite - System.nanoTime();
        if (restante <= 0) throw new IllegalStateException("Comando privado sem resposta no prazo");
        var chave = watcher.poll(restante, TimeUnit.NANOSECONDS);
        if (chave != null) {
          chave.pollEvents();
          chave.reset();
        }
      }
      return json.readTree(ArquivosDeConexao.ler(resposta).getProperty("json"));
    } finally {
      Files.deleteIfExists(resposta); // contém tokens CAS de teste, nunca vai ao log.
    }
  }
}
