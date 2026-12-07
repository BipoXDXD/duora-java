package bipotheking.net.duora.piloto.dominio;

import java.util.List;
import java.util.Objects;

/** Resultado da avaliação do piloto diante da amostra mínima, hipótese e guarda-corpos. */
public record Avaliacao(
    Resultado resultado,
    String sugestao,
    List<String> alertas,
    int encontrosFaltantes,
    int respostasFaltantes,
    long semanasDecorridas) {

  public Avaliacao {
    Objects.requireNonNull(resultado, "resultado");
    Objects.requireNonNull(sugestao, "sugestao");
    Objects.requireNonNull(alertas, "alertas");
    alertas = List.copyOf(alertas);
  }

  public enum Resultado {
    AMOSTRA_INSUFICIENTE,
    VALIDADO,
    PARCIAL,
    NAO_VALIDADO
  }
}
