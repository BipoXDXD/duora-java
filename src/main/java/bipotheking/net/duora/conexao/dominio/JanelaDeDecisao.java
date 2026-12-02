package bipotheking.net.duora.conexao.dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record JanelaDeDecisao(UUID encontroId, Instant abertaEm, Instant prazo, boolean concluida) {

  public JanelaDeDecisao {
    Objects.requireNonNull(encontroId);
    Objects.requireNonNull(abertaEm);
    Objects.requireNonNull(prazo);
  }
}
