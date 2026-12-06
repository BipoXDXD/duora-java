package bipotheking.net.duora.moderacao;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Fotografia agregada das filas de moderação e do estado de SLA no instante da consulta. */
public record EstadoDaFila(
    int p0Pendentes,
    int p1Pendentes,
    int p2Pendentes,
    int fotosPendentes,
    int recursosPendentes,
    int denunciasPublicasPendentes,
    int casosAbertos,
    int vencidas,
    Optional<Instant> maisAntigaPendente,
    Optional<Instant> proximoPrazo) {

  public EstadoDaFila {
    Objects.requireNonNull(maisAntigaPendente, "maisAntigaPendente");
    Objects.requireNonNull(proximoPrazo, "proximoPrazo");
  }
}
