package bipotheking.net.duora.encontro;

import java.util.Objects;

/** Evento publicado na transação de criação de um encontro, sem PII. */
record EncontroCriado(String encontroId, String tipo, String cenarioId) {

  EncontroCriado {
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(tipo, "tipo");
    Objects.requireNonNull(cenarioId, "cenarioId");
  }
}
