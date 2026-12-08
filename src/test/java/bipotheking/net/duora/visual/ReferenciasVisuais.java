package bipotheking.net.duora.visual;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Referência histórica: nenhum PNG ausente, alterado ou omitido pode virar um gate verde. */
final class ReferenciasVisuais {
  private static final Pattern LINHA = Pattern.compile("([a-f0-9]{64})  ([a-z0-9-]+\\.png)");

  private ReferenciasVisuais() {}

  static List<Path> listar(Path pasta, Path manifesto) throws IOException {
    return listar(pasta, manifesto, 22);
  }

  static List<Path> listar(Path pasta, Path manifesto, int quantidadeEsperada) throws IOException {
    List<String> linhas = Files.readAllLines(manifesto);
    if (linhas.size() != quantidadeEsperada) {
      throw new IOException(
          "manifesto deve conter os " + quantidadeEsperada + " casos esperados: " + manifesto);
    }
    Set<String> nomes = new HashSet<>();
    List<Path> referencias = new ArrayList<>();
    for (String linha : linhas) {
      var partes = LINHA.matcher(linha);
      if (!partes.matches() || !nomes.add(partes.group(2))) {
        throw new IOException("nome inválido ou duplicado no manifesto: " + linha);
      }
      Path referencia = pasta.resolve(partes.group(2));
      if (!partes.group(1).equals(sha256(referencia))) {
        throw new IOException("SHA-256 da referência histórica diverge: " + referencia);
      }
      referencias.add(referencia);
    }
    try (Stream<Path> arquivos = Files.list(pasta)) {
      Set<String> encontrados = new HashSet<>();
      arquivos
          .filter(arquivo -> arquivo.toString().endsWith(".png"))
          .forEach(arquivo -> encontrados.add(arquivo.getFileName().toString()));
      if (!encontrados.equals(nomes)) {
        throw new IOException("PNGs da referência não correspondem ao manifesto: " + pasta);
      }
    }
    return referencias.stream().sorted().toList();
  }

  static String sha256(Path arquivo) throws IOException {
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(arquivo)));
    } catch (NoSuchAlgorithmException impossivel) {
      throw new IllegalStateException("JDK sem SHA-256", impossivel);
    }
  }
}
