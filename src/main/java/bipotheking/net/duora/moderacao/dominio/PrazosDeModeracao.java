package bipotheking.net.duora.moderacao.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Cálculo determinístico dos prazos de SLA e vencimento de itens pendentes na fila. */
public record PrazosDeModeracao(Duration p0, Duration p1, Duration p2) {

  public PrazosDeModeracao {
    Objects.requireNonNull(p0, "p0");
    Objects.requireNonNull(p1, "p1");
    Objects.requireNonNull(p2, "p2");
    if (p0.isNegative()
        || p0.isZero()
        || p1.isNegative()
        || p1.isZero()
        || p2.isNegative()
        || p2.isZero()) {
      throw new IllegalArgumentException("Prazos de SLA devem ser positivos");
    }
  }

  public Duration duracao(Severidade severidade) {
    Objects.requireNonNull(severidade, "severidade");
    return switch (severidade) {
      case P0 -> p0;
      case P1 -> p1;
      case P2 -> p2;
    };
  }

  public Instant prazo(Severidade severidade, Instant criadaEm) {
    Objects.requireNonNull(criadaEm, "criadaEm");
    return criadaEm.plus(duracao(severidade));
  }

  public Instant prazoDaFoto(Instant enviadaEm) {
    return prazo(Severidade.P1, enviadaEm);
  }

  public Instant prazoDoRecurso(Instant enviadoEm) {
    return prazo(Severidade.P2, enviadoEm);
  }

  public boolean vencida(Instant prazo, Instant agora) {
    Objects.requireNonNull(prazo, "prazo");
    Objects.requireNonNull(agora, "agora");
    return agora.isAfter(prazo);
  }
}
