package bipotheking.net.duora.sala.dominio;

import java.time.Instant;
import java.util.Objects;

/**
 * Uma espera que terminou, sem a conta (tabela {@code espera_concluida}, V55). {@code pareada} só
 * quando os dois do par chegaram ao encontro; aí {@code saiuEm} é a hora em que o par se formou.
 */
public record Espera(Instant entrouEm, Instant saiuEm, boolean pareada) {

  public Espera {
    Objects.requireNonNull(entrouEm, "entrouEm");
    Objects.requireNonNull(saiuEm, "saiuEm");
    if (saiuEm.isBefore(entrouEm)) {
      throw new IllegalArgumentException("saiuEm antes de entrouEm");
    }
  }

  /**
   * A espera de quem saiu da fila agora. A entrada pode ter sido gravada por outra instância, com o
   * relógio um pouco à frente: uma saída antes da entrada vira espera zero, em vez de derrubar a
   * transação da saída.
   */
  public static Espera concluida(Instant entrouEm, Instant saiuEm, boolean pareada) {
    return new Espera(entrouEm, saiuEm.isBefore(entrouEm) ? entrouEm : saiuEm, pareada);
  }
}
