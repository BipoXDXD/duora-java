package bipotheking.net.duora.encontro.dominio;

import java.util.Objects;

/** Resposta das regras de fase a um pedido: o retrato atualizado ou a recusa. */
public sealed interface DecisaoDoEncontro
    permits DecisaoDoEncontro.Aceita, DecisaoDoEncontro.Recusada {

  record Aceita(RetratoDoEncontro retrato) implements DecisaoDoEncontro {
    public Aceita {
      Objects.requireNonNull(retrato);
    }
  }

  record Recusada(RecusaDoEncontro recusa) implements DecisaoDoEncontro {
    public Recusada {
      Objects.requireNonNull(recusa);
    }
  }
}
