package bipotheking.net.duora.conexao;

import bipotheking.net.duora.pareamento.ParDeContas;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Conexão mútua criada após resposta {@code SIM} dos dois participantes do encontro. */
public record Conexao(UUID id, ParDeContas par, Instant criadaEm) {

  public Conexao {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(par, "par");
    Objects.requireNonNull(criadaEm, "criadaEm");
  }
}
