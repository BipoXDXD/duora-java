package bipotheking.net.duora.conexao;

import bipotheking.net.duora.pareamento.ParDeContas;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Revogação síncrona na transação do vínculo, compartilhada por todos os motivos. */
public record ConexaoDesfeita(UUID conexaoId, ParDeContas par, Instant em) {

  public ConexaoDesfeita {
    Objects.requireNonNull(conexaoId, "conexaoId");
    Objects.requireNonNull(par, "par");
    Objects.requireNonNull(em, "em");
  }
}
