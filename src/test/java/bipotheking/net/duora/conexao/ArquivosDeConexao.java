package bipotheking.net.duora.conexao;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Properties;

/** Arquivos privados de controle da fixture; nenhum conteúdo é enviado ao log. */
final class ArquivosDeConexao {
  private ArquivosDeConexao() {}

  static void gravar(Path destino, Properties valores) throws IOException {
    Path temporario =
        Files.createTempFile(
            destino.getParent(),
            "controle-",
            ".tmp",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    try {
      try (var saida = Files.newOutputStream(temporario)) {
        valores.store(saida, "Fixture de integração; não publicar");
      }
      Files.move(
          temporario, destino, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temporario);
    }
  }

  static Properties ler(Path caminho) throws IOException {
    Properties propriedades = new Properties();
    try (var entrada = Files.newInputStream(caminho)) {
      propriedades.load(entrada);
    }
    return propriedades;
  }
}
