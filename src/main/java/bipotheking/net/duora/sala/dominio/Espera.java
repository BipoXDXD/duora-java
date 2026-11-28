package bipotheking.net.duora.sala.dominio;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Uma espera que terminou, sem a conta (tabela {@code espera_concluida}, V55). {@code pareada} só
 * quando os dois do par chegaram ao encontro; aí a saída é a hora em que o par se formou. A espera
 * gravada sai de {@link #concluida}, sem nenhum instante mais preciso que a hora.
 */
public record Espera(Instant entrouEm, Instant saiuEm, boolean pareada) {

  /** A espera gravada é a real arredondada a múltiplos deste passo. */
  static final Duration PASSO_DA_DURACAO = Duration.ofSeconds(30);

  public Espera {
    Objects.requireNonNull(entrouEm, "entrouEm");
    Objects.requireNonNull(saiuEm, "saiuEm");
    if (saiuEm.isBefore(entrouEm)) {
      throw new IllegalArgumentException("saiuEm antes de entrouEm");
    }
  }

  /**
   * A espera de quem saiu da fila, pronta para gravar sem permitir chegar à conta por um join de
   * horário com outra tabela (eventos, cenários jogados). A saída é truncada à hora cheia em UTC
   * (São Paulo fica a horas inteiras de UTC, então a hora local também é cheia), e a entrada é a
   * saída truncada menos a espera real arredondada a 30 s (metade para cima). A duração vale para a
   * mediana e a hora da saída, para os picos.
   *
   * <p>A entrada pode ter sido gravada por outra instância, com o relógio um pouco à frente: uma
   * saída antes da entrada vira espera zero, em vez de derrubar a transação da saída.
   */
  public static Espera concluida(Instant entrouEm, Instant saiuEm, boolean pareada) {
    long real = saiuEm.isBefore(entrouEm) ? 0 : Duration.between(entrouEm, saiuEm).toMillis();
    long passo = PASSO_DA_DURACAO.toMillis();
    Duration arredondada = Duration.ofMillis((real + passo / 2) / passo * passo);
    Instant saida = saiuEm.truncatedTo(ChronoUnit.HOURS);
    return new Espera(saida.minus(arredondada), saida, pareada);
  }
}
