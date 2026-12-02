package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record DecisaoRegistrada(
    UUID encontroId, ContaId contaId, Resposta resposta, boolean automatica, Instant respondidaEm) {

  public DecisaoRegistrada {
    Objects.requireNonNull(encontroId);
    Objects.requireNonNull(contaId);
    Objects.requireNonNull(resposta);
    Objects.requireNonNull(respondidaEm);
  }
}
