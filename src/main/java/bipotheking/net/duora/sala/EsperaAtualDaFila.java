package bipotheking.net.duora.sala;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Fotografia instantânea das pessoas na fila aguardando vaga de encontro. */
public record EsperaAtualDaFila(int aguardandoVaga, Optional<Instant> esperaMaisLongaDesde) {

  public EsperaAtualDaFila {
    Objects.requireNonNull(esperaMaisLongaDesde, "esperaMaisLongaDesde");
  }
}
