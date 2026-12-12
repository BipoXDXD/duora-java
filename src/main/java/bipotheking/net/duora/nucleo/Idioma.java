package bipotheking.net.duora.nucleo;

import java.util.Arrays;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Os idiomas do Duora. O código é o valor do cookie, do banco e do site. */
public enum Idioma {
  PT("pt"),
  EN("en");

  private final String codigo;

  Idioma(String codigo) {
    this.codigo = codigo;
  }

  public String codigo() {
    return codigo;
  }

  /** O idioma com exatamente esse código; vazio se não houver. */
  public static Optional<Idioma> deCodigo(@Nullable String codigo) {
    return Arrays.stream(values()).filter(idioma -> idioma.codigo.equals(codigo)).findFirst();
  }
}
