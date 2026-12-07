package bipotheking.net.duora.visual;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReferenciasVisuaisTest {

  // SHA-256 conhecido do byte ASCII 'a'; não é calculado pelo código sob teste.
  private static final String SHA_A =
      "ca978112ca1bbdcafac231b39a23dc4da786eff8147c4e72b9807785afee48bb";

  @TempDir Path pasta;

  @Test
  void aceitaTodosOsArquivosAutenticadosPeloManifesto() throws IOException {
    Path manifesto = preparar();

    List<Path> referencias = ReferenciasVisuais.listar(pasta, manifesto);

    assertEquals(22, referencias.size());
    assertEquals("captura-00.png", referencias.getFirst().getFileName().toString());
    assertEquals("captura-21.png", referencias.getLast().getFileName().toString());
  }

  @Test
  void rejeitaReferenciaComBytesAlterados() throws IOException {
    Path manifesto = preparar();
    Files.writeString(pasta.resolve("captura-04.png"), "b");

    IOException falha =
        assertThrows(IOException.class, () -> ReferenciasVisuais.listar(pasta, manifesto));

    assertTrue(falha.getMessage().contains("SHA-256"));
    assertTrue(falha.getMessage().contains("captura-04.png"));
  }

  @Test
  void rejeitaReferenciaAusente() throws IOException {
    Path manifesto = preparar();
    Files.delete(pasta.resolve("captura-09.png"));

    assertThrows(IOException.class, () -> ReferenciasVisuais.listar(pasta, manifesto));
  }

  @Test
  void rejeitaManifestoQueOmiteUmCaso() throws IOException {
    Path manifesto = preparar();
    Files.write(manifesto, Files.readAllLines(manifesto).subList(0, 21));

    assertThrows(IOException.class, () -> ReferenciasVisuais.listar(pasta, manifesto));
  }

  @Test
  void rejeitaManifestoQueDuplicaUmCaso() throws IOException {
    Path manifesto = preparar();
    List<String> linhas = new ArrayList<>(Files.readAllLines(manifesto));
    linhas.set(21, linhas.getFirst());
    Files.write(manifesto, linhas);

    assertThrows(IOException.class, () -> ReferenciasVisuais.listar(pasta, manifesto));
  }

  @Test
  void rejeitaPngNaoDeclaradoNoManifesto() throws IOException {
    Path manifesto = preparar();
    Files.writeString(pasta.resolve("extra.png"), "a");

    assertThrows(IOException.class, () -> ReferenciasVisuais.listar(pasta, manifesto));
  }

  @Test
  void rejeitaNomeQueEscapaDaPastaDeReferencia() throws IOException {
    Path manifesto = preparar();
    List<String> linhas = new ArrayList<>(Files.readAllLines(manifesto));
    linhas.set(0, SHA_A + "  ../fora.png");
    Files.write(manifesto, linhas);

    assertThrows(IOException.class, () -> ReferenciasVisuais.listar(pasta, manifesto));
  }

  @Test
  void aceitaTodosOsArquivosAutenticadosParaMotor3dCom28Casos() throws IOException {
    List<String> linhas = new ArrayList<>();
    for (int i = 0; i < 28; i++) {
      String nome = "captura-%02d.png".formatted(i);
      Files.writeString(pasta.resolve(nome), "a");
      linhas.add(SHA_A + "  " + nome);
    }
    Path manifesto = Files.write(pasta.resolve("antes.sha256"), linhas);

    List<Path> referencias = ReferenciasVisuais.listar(pasta, manifesto, 28);

    assertEquals(28, referencias.size());
  }

  private Path preparar() throws IOException {
    List<String> linhas = new ArrayList<>();
    for (int i = 0; i < 22; i++) {
      String nome = "captura-%02d.png".formatted(i);
      Files.writeString(pasta.resolve(nome), "a");
      linhas.add(SHA_A + "  " + nome);
    }
    return Files.write(pasta.resolve("antes.sha256"), linhas);
  }
}
