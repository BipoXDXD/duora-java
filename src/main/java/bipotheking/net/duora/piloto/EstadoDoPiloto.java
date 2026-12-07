package bipotheking.net.duora.piloto;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Retrato administrativo da configuração viva do piloto e da ocupação atual da fila. */
public record EstadoDoPiloto(
    boolean cadastroAberto,
    int maximoSimultaneos,
    int encontrosAtivos,
    int aguardandoVaga,
    Optional<Instant> esperaMaisLonga) {

  public EstadoDoPiloto {
    Objects.requireNonNull(esperaMaisLonga, "esperaMaisLonga");
  }
}
