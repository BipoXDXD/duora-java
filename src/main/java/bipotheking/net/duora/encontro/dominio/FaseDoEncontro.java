package bipotheking.net.duora.encontro.dominio;

import bipotheking.net.duora.game.Assento;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Fase do encontro, independente da fase do jogo e do label persistido no formato1. */
public sealed interface FaseDoEncontro {
  record AguardandoConvidado(Instant abertoEm) implements FaseDoEncontro {
    public AguardandoConvidado {
      Objects.requireNonNull(abertoEm);
    }
  }

  record AguardandoPresenca(Instant pareadoEm, Set<Assento> presentes) implements FaseDoEncontro {
    public AguardandoPresenca {
      Objects.requireNonNull(pareadoEm);
      presentes = Set.copyOf(presentes);
    }
  }

  record EmAndamento(Instant iniciadoEm, Optional<PedidoDeEncerrar> pedido)
      implements FaseDoEncontro {
    public EmAndamento {
      Objects.requireNonNull(iniciadoEm);
      Objects.requireNonNull(pedido);
    }
  }

  record Encerrado(MotivoEncerramento motivo, Instant em, Optional<Assento> quem)
      implements FaseDoEncontro {
    public Encerrado {
      Objects.requireNonNull(motivo);
      Objects.requireNonNull(em);
      Objects.requireNonNull(quem);
    }
  }
}
