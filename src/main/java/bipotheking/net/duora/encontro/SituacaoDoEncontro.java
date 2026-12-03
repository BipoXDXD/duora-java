package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Visão reduzida do estado do encontro da conta para autorizar leitura e envio no chat. */
public sealed interface SituacaoDoEncontro {

  record EmAndamento(UUID encontroId, List<ContaId> participantes, boolean imagensHabilitadas)
      implements SituacaoDoEncontro {
    public EmAndamento {
      Objects.requireNonNull(encontroId);
      participantes = List.copyOf(participantes);
    }

    public EmAndamento(UUID encontroId, List<ContaId> participantes) {
      this(encontroId, participantes, false);
    }
  }

  record SemChat() implements SituacaoDoEncontro {}

  record ForaDeEncontro() implements SituacaoDoEncontro {}
}
