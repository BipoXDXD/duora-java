package bipotheking.net.duora.voz;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Visão pública da chamada para o participante autenticado, sem expor {@code ContaId}. */
public record VisaoDaChamada(
    UUID chamadaId,
    ContextoDeVoz contexto,
    EstadoDaChamada estado,
    boolean educado,
    long versao,
    long negociacao,
    Optional<Instant> toqueAte,
    Participacao participacao,
    boolean meuMicrofone,
    boolean microfoneDoOutro) {

  public VisaoDaChamada {
    Objects.requireNonNull(chamadaId, "chamadaId");
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(estado, "estado");
    if (versao < 0) {
      throw new IllegalArgumentException("versao deve ser não negativa");
    }
    if (negociacao < 0) {
      throw new IllegalArgumentException("negociacao deve ser não negativa");
    }
    Objects.requireNonNull(toqueAte, "toqueAte");
    Objects.requireNonNull(participacao, "participacao");
  }
}
