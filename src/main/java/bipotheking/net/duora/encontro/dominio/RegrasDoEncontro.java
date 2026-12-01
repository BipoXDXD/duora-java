package bipotheking.net.duora.encontro.dominio;

import bipotheking.net.duora.encontro.LimitesDoEncontro;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.EmAndamento;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Consultas puras da fase do encontro, sem relógio de sistema, transição ou efeito externo. */
public final class RegrasDoEncontro {
  private RegrasDoEncontro() {}

  /** Só o início confirmado do encontro define o término; espera e encerramento não o renovam. */
  public static Optional<Instant> terminaEm(FaseDoEncontro fase, LimitesDoEncontro limites) {
    Objects.requireNonNull(limites);
    return switch (fase) {
      case EmAndamento andamento -> Optional.of(terminoDe(andamento, limites));
      case FaseDoEncontro.AguardandoConvidado ignorada -> Optional.empty();
      case FaseDoEncontro.AguardandoPresenca ignorada -> Optional.empty();
      case FaseDoEncontro.Encerrado ignorada -> Optional.empty();
    };
  }

  /** Intervalo fechado no começo do aviso e aberto no término; nunca antes do início. */
  public static boolean emAvisoFinal(
      FaseDoEncontro fase, Instant agora, LimitesDoEncontro limites) {
    Objects.requireNonNull(agora);
    Objects.requireNonNull(limites);
    return switch (fase) {
      case EmAndamento andamento -> {
        Instant termino = terminoDe(andamento, limites);
        yield !agora.isBefore(andamento.iniciadoEm())
            && !agora.isBefore(termino.minus(limites.aviso()))
            && agora.isBefore(termino);
      }
      case FaseDoEncontro.AguardandoConvidado ignorada -> false;
      case FaseDoEncontro.AguardandoPresenca ignorada -> false;
      case FaseDoEncontro.Encerrado ignorada -> false;
    };
  }

  private static Instant terminoDe(EmAndamento fase, LimitesDoEncontro limites) {
    return fase.iniciadoEm().plus(limites.duracao());
  }
}
