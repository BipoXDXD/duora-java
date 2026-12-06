package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.Severidade;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Item resumido da fila administrativa de denúncias pendentes. */
public record DenunciaNaFila(
    UUID id,
    MotivoDenuncia motivo,
    Severidade severidade,
    String origem,
    String denunciadoApelido,
    Instant criadaEm,
    Instant prazo,
    boolean vencida,
    String contexto) {

  public DenunciaNaFila {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(severidade, "severidade");
    Objects.requireNonNull(origem, "origem");
    Objects.requireNonNull(denunciadoApelido, "denunciadoApelido");
    Objects.requireNonNull(criadaEm, "criadaEm");
    Objects.requireNonNull(prazo, "prazo");
    Objects.requireNonNull(contexto, "contexto");
  }
}
