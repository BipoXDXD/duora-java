package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Item da fila administrativa de pedidos de revisão contra banimento. */
public record RecursoNaFila(
    UUID id,
    ContaId contaId,
    String apelido,
    String texto,
    MotivoBanimento motivoBanimento,
    String regraTexto,
    @Nullable UUID denunciaId,
    Instant banidaEm,
    Instant enviadoEm,
    Instant liberadoParaDecisaoEm,
    Instant prazo,
    boolean vencida) {

  public RecursoNaFila {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(contaId, "contaId");
    Objects.requireNonNull(apelido, "apelido");
    Objects.requireNonNull(texto, "texto");
    Objects.requireNonNull(motivoBanimento, "motivoBanimento");
    Objects.requireNonNull(regraTexto, "regraTexto");
    Objects.requireNonNull(banidaEm, "banidaEm");
    Objects.requireNonNull(enviadoEm, "enviadoEm");
    Objects.requireNonNull(liberadoParaDecisaoEm, "liberadoParaDecisaoEm");
    Objects.requireNonNull(prazo, "prazo");
  }
}
