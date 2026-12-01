package bipotheking.net.duora.room.infra;

import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.room.RepositorioDeSalas.Pessoa;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Formato fechado; IDs do catálogo substituem objetos e tipos Java arbitrários. */
record SnapshotSalaV1(
    Map<Assento, Pessoa> participantes,
    @Nullable Pessoa reservado,
    Set<Assento> reivindicados,
    Map<Assento, Instant> ultimoContato,
    EstadoV1 estado) {

  record EstadoV1(
      String fase,
      long versao,
      Map<String, String> composicao,
      Set<Assento> prontos,
      @Nullable SinalV1 sinal,
      @Nullable AberturaV1 abertura,
      @Nullable Assento pedidoDeAjuste) {}

  record SinalV1(String peca, Assento deAssento, String destino, Instant expiraEm) {}

  record AberturaV1(
      Instant iniciadaEm,
      Map<Assento, Instant> toques,
      @Nullable Instant concluidaEm,
      boolean acesa) {}

  @Override
  public String toString() {
    return "SnapshotSalaV1[***]";
  }
}
