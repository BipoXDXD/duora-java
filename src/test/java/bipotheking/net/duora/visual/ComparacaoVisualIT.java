package bipotheking.net.duora.visual;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/** Todos os casos do motor 3D (22 do terraço + 6 da praia): obrigatórios no perfil visual. */
class ComparacaoVisualIT {

  @TestFactory
  Stream<DynamicTest> capturasDeDepoisBatemComAsDeAntes() throws IOException {
    Path referencia = Path.of("src/test/resources/visual/motor-3d");
    Path manifesto = referencia.resolve("antes.sha256");
    // Digest do manifesto auditado do motor 3D, não calculado a partir do HEAD.
    assertEquals(
        "60891e23d66f1e914b0a5e45b16fab35c53099270bf483b3685916f978d0e3f8",
        ReferenciasVisuais.sha256(manifesto),
        "o manifesto visual de referência foi alterado");
    Path depois = Path.of(System.getProperty("visual.saida", "target/visual-capturas"));
    return ReferenciasVisuais.listar(referencia.resolve("antes"), manifesto, 28).stream()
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
