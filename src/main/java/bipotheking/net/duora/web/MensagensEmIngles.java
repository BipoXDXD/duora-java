package bipotheking.net.duora.web;

import bipotheking.net.duora.nucleo.Idioma;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * As frases dos erros da API em inglês, com a frase em português como chave. Mudar uma frase no
 * código pede mudar a chave aqui: nos testes, frase sem tradução derruba a resposta ({@link
 * TraducaoDeProblemas}).
 *
 * <p>Uma chave que começa com {@code {}} casa com qualquer texto no lugar dele, como o apelido de
 * quem ocupou o lugar; a tradução começa com o mesmo {@code {}}.
 */
@Component
public class MensagensEmIngles {

  static final String ARQUIVO = "idioma/mensagens.en.json";
  private static final String NOME = "{}";

  private final Map<String, String> porFrase;

  MensagensEmIngles(JsonMapper json) {
    try (InputStream arquivo = new ClassPathResource(ARQUIVO).getInputStream()) {
      this.porFrase =
          Map.copyOf(json.readValue(arquivo, new TypeReference<Map<String, String>>() {}));
    } catch (IOException erro) {
      throw new UncheckedIOException("Não foi possível ler " + ARQUIVO, erro);
    }
  }

  /**
   * A frase fixa no idioma pedido, para o que sai fora de uma resposta de erro. Sem tradução, sai
   * em português.
   */
  public String no(Idioma idioma, String portugues) {
    return switch (idioma) {
      case PT -> portugues;
      case EN -> de(portugues).orElse(portugues);
    };
  }

  Optional<String> de(String portugues) {
    return Optional.ofNullable(porFrase.get(portugues)).or(() -> comNome(portugues));
  }

  private Optional<String> comNome(String portugues) {
    return porFrase.entrySet().stream()
        .filter(frase -> frase.getKey().startsWith(NOME))
        .filter(frase -> portugues.endsWith(semNome(frase.getKey())))
        .findFirst()
        .map(frase -> {
          int fimDoNome = portugues.length() - semNome(frase.getKey()).length();
          return portugues.substring(0, fimDoNome) + semNome(frase.getValue());
        });
  }

  private static String semNome(String frase) {
    return frase.substring(NOME.length());
  }
}
