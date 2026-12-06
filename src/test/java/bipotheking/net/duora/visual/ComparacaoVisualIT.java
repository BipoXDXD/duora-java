package bipotheking.net.duora.visual;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/** Todos os casos reais da antiga fábrica condicional: obrigatórios no perfil visual. */
class ComparacaoVisualIT {

  @TestFactory
  Stream<DynamicTest> capturasDeDepoisBatemComAsDeAntes() throws IOException {
    Path referencia = Path.of("src/test/resources/visual/etapa-1a");
    Path manifesto = referencia.resolve("antes.sha256");
    // Digest do manifesto histórico preservado, não calculado a partir do HEAD.
    assertEquals(
        "9af48124fa811cf4f65de5a036b91f1a5b3bc9972350a701a3ea3bf953bb2f47",
        ReferenciasVisuais.sha256(manifesto),
        "o manifesto histórico foi alterado");
    Path depois = Path.of(System.getProperty("visual.saida", "target/visual-capturas"));
    return ReferenciasVisuais.listar(referencia.resolve("antes"), manifesto).stream()
        .map(antes -> {
          String nome = antes.getFileName().toString();
          return DynamicTest.dynamicTest(
              nome,
              () -> {
                var resultado =
                    ComparadorDeCapturas.comparar(
                        antes, depois.resolve(nome), depois.resolve("diff").resolve(nome));
                assertTrue(resultado.passa(), nome + ": " + resultado);
              });
        });
  }
}
