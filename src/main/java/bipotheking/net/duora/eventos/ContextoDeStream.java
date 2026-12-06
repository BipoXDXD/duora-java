package bipotheking.net.duora.eventos;

import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Projeção pública interna do stream SSE para filtros efêmeros sem expor {@code eventos.dominio}.
 */
public record ContextoDeStream(
    UUID id, UUID instancia, ContaId conta, UUID sessao, long geracao, Optional<UUID> clienteId) {

  public ContextoDeStream {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(instancia, "instancia");
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(sessao, "sessao");
    if (geracao < 0) {
      throw new IllegalArgumentException("geracao deve ser não negativa");
    }
    Objects.requireNonNull(clienteId, "clienteId");
  }
}
