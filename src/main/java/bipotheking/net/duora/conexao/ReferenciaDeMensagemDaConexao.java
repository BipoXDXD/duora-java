package bipotheking.net.duora.conexao;

import java.util.Objects;
import java.util.UUID;

/** Sucesso idempotente sem conteúdo; a resolução exige autorização atual. */
public record ReferenciaDeMensagemDaConexao(UUID conexaoId, UUID mensagemId) {
  public ReferenciaDeMensagemDaConexao {
    Objects.requireNonNull(conexaoId, "conexaoId");
    Objects.requireNonNull(mensagemId, "mensagemId");
  }
}
