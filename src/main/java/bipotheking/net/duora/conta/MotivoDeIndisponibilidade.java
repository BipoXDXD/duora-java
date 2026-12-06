package bipotheking.net.duora.conta;

import java.util.Optional;

/**
 * Fornece o motivo legível de indisponibilidade de uma conta suspensa ou banida, sem criar
 * dependência de {@code conta} para {@code moderacao}.
 */
public interface MotivoDeIndisponibilidade {

  Optional<String> motivo(ContaId conta, EstadoConta estado);
}
