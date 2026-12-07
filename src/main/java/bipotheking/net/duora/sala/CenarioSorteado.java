package bipotheking.net.duora.sala;

import java.util.Objects;

/**
 * Evento emitido quando o sistema sorteia o cenário de um encontro (pareamento ou convite privado).
 * Carrega apenas identificadores técnicos, sem PII.
 */
public record CenarioSorteado(String cenarioId, String origem) {

  public CenarioSorteado {
    Objects.requireNonNull(cenarioId, "cenarioId");
    Objects.requireNonNull(origem, "origem");
  }
}
