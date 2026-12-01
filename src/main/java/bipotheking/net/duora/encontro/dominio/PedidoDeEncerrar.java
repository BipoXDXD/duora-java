package bipotheking.net.duora.encontro.dominio;

import bipotheking.net.duora.game.Assento;
import java.time.Instant;
import java.util.Objects;

/** Pedido do assento para encerrar por acordo; as transições são decididas pelas regras. */
public record PedidoDeEncerrar(Assento de, Instant em) {
  public PedidoDeEncerrar {
    Objects.requireNonNull(de);
    Objects.requireNonNull(em);
  }
}
