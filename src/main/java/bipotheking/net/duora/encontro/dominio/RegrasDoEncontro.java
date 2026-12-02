package bipotheking.net.duora.encontro.dominio;

import bipotheking.net.duora.encontro.LimitesDoEncontro;
import bipotheking.net.duora.encontro.dominio.DecisaoDoEncontro.Aceita;
import bipotheking.net.duora.encontro.dominio.DecisaoDoEncontro.Recusada;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoConvidado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoPresenca;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.EmAndamento;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.Encerrado;
import bipotheking.net.duora.game.Assento;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Regras puras da fase do encontro, sem relógio de sistema ou efeito externo. */
public final class RegrasDoEncontro {
  private static final Set<Assento> DOIS_ASSENTOS = Set.of(Assento.A, Assento.B);

  private RegrasDoEncontro() {}

  /** Só o início confirmado do encontro define o término; espera e encerramento não o renovam. */
  public static Optional<Instant> terminaEm(FaseDoEncontro fase, LimitesDoEncontro limites) {
    Objects.requireNonNull(limites);
    return switch (fase) {
      case EmAndamento andamento -> Optional.of(terminoDe(andamento, limites));
      case AguardandoConvidado _ -> Optional.empty();
      case AguardandoPresenca _ -> Optional.empty();
      case Encerrado _ -> Optional.empty();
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
      case AguardandoConvidado _ -> false;
      case AguardandoPresenca _ -> false;
      case Encerrado _ -> false;
    };
  }

  /**
   * Registra a chegada do participante na fase atual. Quando os dois assentos ficam presentes na
   * espera, o encontro passa a {@link EmAndamento} com o relógio de 30 min começando agora.
   */
  public static DecisaoDoEncontro registrarPresenca(
      RetratoDoEncontro retrato, Assento quem, Instant agora) {
    Objects.requireNonNull(retrato);
    Objects.requireNonNull(quem);
    Objects.requireNonNull(agora);
    if (!retrato.participantes().containsKey(quem)) {
      return recusar();
    }
    return switch (retrato.fase()) {
      case AguardandoConvidado _ -> aceitar(retrato);
      case AguardandoPresenca(Instant pareadoEm, Set<Assento> presentes) -> {
        if (presentes.contains(quem)) {
          yield aceitar(retrato);
        }
        EnumSet<Assento> novos =
            presentes.isEmpty() ? EnumSet.noneOf(Assento.class) : EnumSet.copyOf(presentes);
        novos.add(quem);
        FaseDoEncontro proxima =
            novos.containsAll(DOIS_ASSENTOS)
                ? new EmAndamento(agora, Optional.empty())
                : new AguardandoPresenca(pareadoEm, novos);
        yield aceitar(retrato.comFase(proxima));
      }
      case EmAndamento _ -> aceitar(retrato);
      case Encerrado _ -> recusar();
    };
  }

  /**
   * Abre um pedido para encerrar antes do tempo. Só vale em {@link EmAndamento} dentro da duração e
   * sem outro pedido ainda vigente; pedido já vencido pode ser substituído.
   */
  public static DecisaoDoEncontro pedirEncerramento(
      RetratoDoEncontro retrato, Assento quem, Instant agora, LimitesDoEncontro limites) {
    Objects.requireNonNull(retrato);
    Objects.requireNonNull(quem);
    Objects.requireNonNull(agora);
    Objects.requireNonNull(limites);
    if (!retrato.participantes().containsKey(quem)) {
      return recusar();
    }
    return switch (retrato.fase()) {
      case EmAndamento andamento -> {
        if (!agora.isBefore(terminoDe(andamento, limites))) {
          yield recusar();
        }
        Optional<PedidoDeEncerrar> pedido = andamento.pedido();
        if (pedido.isPresent()
            && agora.isBefore(pedido.get().em().plus(limites.pedidoDeEncerrar()))) {
          yield recusar();
        }
        yield aceitar(
            retrato.comFase(
                new EmAndamento(
                    andamento.iniciadoEm(), Optional.of(new PedidoDeEncerrar(quem, agora)))));
      }
      case AguardandoConvidado _, AguardandoPresenca _, Encerrado _ -> recusar();
    };
  }

  /**
   * Responde ao pedido de encerrar vigente. Só o outro participante pode responder e apenas antes
   * do vencimento determinístico de {@link LimitesDoEncontro#pedidoDeEncerrar()}.
   */
  public static DecisaoDoEncontro responderPedido(
      RetratoDoEncontro retrato,
      Assento quem,
      boolean aceito,
      Instant agora,
      LimitesDoEncontro limites) {
    Objects.requireNonNull(retrato);
    Objects.requireNonNull(quem);
    Objects.requireNonNull(agora);
    Objects.requireNonNull(limites);
    if (!retrato.participantes().containsKey(quem)) {
      return recusar();
    }
    return switch (retrato.fase()) {
      case EmAndamento andamento -> {
        if (!agora.isBefore(terminoDe(andamento, limites))) {
          yield recusar();
        }
        Optional<PedidoDeEncerrar> pedido = andamento.pedido();
        if (pedido.isEmpty()) {
          yield recusar();
        }
        PedidoDeEncerrar atual = pedido.get();
        if (atual.de() == quem || !agora.isBefore(atual.em().plus(limites.pedidoDeEncerrar()))) {
          yield recusar();
        }
        FaseDoEncontro proxima =
            aceito
                ? new Encerrado(MotivoEncerramento.ACORDO, agora, Optional.empty())
                : new EmAndamento(andamento.iniciadoEm(), Optional.empty());
        yield aceitar(retrato.comFase(proxima));
      }
      case AguardandoConvidado _, AguardandoPresenca _, Encerrado _ -> recusar();
    };
  }

  /**
   * Registra ou retira o consentimento para envio de imagens no encontro em andamento antes do
   * término. Qualquer um pode desligar imediatamente.
   */
  public static DecisaoDoEncontro consentirImagens(
      RetratoDoEncontro retrato,
      Assento quem,
      boolean aceito,
      Instant agora,
      LimitesDoEncontro limites) {
    Objects.requireNonNull(retrato);
    Objects.requireNonNull(quem);
    Objects.requireNonNull(agora);
    Objects.requireNonNull(limites);
    if (!retrato.participantes().containsKey(quem)) {
      return recusar();
    }
    return switch (retrato.fase()) {
      case EmAndamento andamento -> {
        if (!agora.isBefore(terminoDe(andamento, limites))) {
          yield recusar();
        }
        EnumSet<Assento> atualizado =
            retrato.consentimentoDeImagens().isEmpty()
                ? EnumSet.noneOf(Assento.class)
                : EnumSet.copyOf(retrato.consentimentoDeImagens());
        if (aceito) {
          atualizado.add(quem);
        } else {
          atualizado.remove(quem);
        }
        yield aceitar(retrato.comConsentimentoDeImagens(atualizado));
      }
      case AguardandoConvidado _, AguardandoPresenca _, Encerrado _ -> recusar();
    };
  }

  /** Saída unilateral de qualquer participante válido antes do encerramento. */
  public static DecisaoDoEncontro sair(RetratoDoEncontro retrato, Assento quem, Instant agora) {
    Objects.requireNonNull(retrato);
    Objects.requireNonNull(quem);
    Objects.requireNonNull(agora);
    if (!retrato.participantes().containsKey(quem)) {
      return recusar();
    }
    return encerrarPor(retrato, MotivoEncerramento.SAIU, Optional.of(quem), agora);
  }

  /** Encerra um encontro ainda não encerrado pelo motivo e autor informados. */
  public static DecisaoDoEncontro encerrarPor(
      RetratoDoEncontro retrato, MotivoEncerramento motivo, Optional<Assento> quem, Instant agora) {
    Objects.requireNonNull(retrato);
    Objects.requireNonNull(motivo);
    Objects.requireNonNull(quem);
    Objects.requireNonNull(agora);
    if (quem.isPresent() && !retrato.participantes().containsKey(quem.get())) {
      return recusar();
    }
    return switch (retrato.fase()) {
      case Encerrado _ -> recusar();
      case AguardandoConvidado _, AguardandoPresenca _, EmAndamento _ ->
          aceitar(retrato.comFase(new Encerrado(motivo, agora, quem)));
    };
  }

  /**
   * Aplica vencimentos determinísticos de convite, ausência pós-pareamento, duração de 30 min e
   * pedido de encerrar sem resposta.
   */
  public static RetratoDoEncontro vencer(
      RetratoDoEncontro retrato, Instant agora, LimitesDoEncontro limites, Duration prazoAusencia) {
    Objects.requireNonNull(retrato);
    Objects.requireNonNull(agora);
    Objects.requireNonNull(limites);
    Objects.requireNonNull(prazoAusencia);
    return switch (retrato.fase()) {
      case AguardandoConvidado(Instant abertoEm) -> {
        Instant limite = abertoEm.plus(limites.conviteSemConvidado());
        yield !agora.isBefore(limite)
            ? retrato.comFase(
                new Encerrado(MotivoEncerramento.CONVITE_EXPIROU, limite, Optional.empty()))
            : retrato;
      }
      case AguardandoPresenca(Instant pareadoEm, Set<Assento> presentes) -> {
        Instant limite = pareadoEm.plus(prazoAusencia);
        yield !presentes.containsAll(DOIS_ASSENTOS) && agora.isAfter(limite)
            ? retrato.comFase(new Encerrado(MotivoEncerramento.CANCELADO, limite, Optional.empty()))
            : retrato;
      }
      case EmAndamento(Instant iniciadoEm, Optional<PedidoDeEncerrar> pedido) -> {
        Instant limite = iniciadoEm.plus(limites.duracao());
        if (!agora.isBefore(limite)) {
          yield retrato.comFase(
              new Encerrado(MotivoEncerramento.TEMPO_ESGOTADO, limite, Optional.empty()));
        }
        if (pedido.isPresent()
            && !agora.isBefore(pedido.get().em().plus(limites.pedidoDeEncerrar()))) {
          yield retrato.comFase(new EmAndamento(iniciadoEm, Optional.empty()));
        }
        yield retrato;
      }
      case Encerrado _ -> retrato;
    };
  }

  private static DecisaoDoEncontro aceitar(RetratoDoEncontro retrato) {
    return new Aceita(retrato);
  }

  private static DecisaoDoEncontro recusar() {
    return new Recusada(RecusaDoEncontro.ACAO_INVALIDA);
  }

  private static Instant terminoDe(EmAndamento fase, LimitesDoEncontro limites) {
    return fase.iniciadoEm().plus(limites.duracao());
  }
}
