package bipotheking.net.duora.sala.dominio;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * O movimento da fila: a espera típica de quem foi pareado, em minutos, e as horas do dia (0 a 23,
 * crescentes) com mais gente entrando. Sem amostra bastante, a espera vem vazia e as horas, sem
 * nenhuma.
 */
public record Movimento(OptionalInt esperaTipicaMinutos, List<Integer> horasDePico) {

  public Movimento {
    Objects.requireNonNull(esperaTipicaMinutos, "esperaTipicaMinutos");
    horasDePico = List.copyOf(horasDePico);
  }
}
