package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Optional;

/** Regra temporal pura; não muda pendências, preferências ou quotas. */
public class LembreteDeConversa {
  public Optional<Lembrete> pendencia(
      Instant conexaoCriadaEm, Optional<UltimaMensagem> ultima, ContaId eu, Instant agora) {
    if (ultima.isEmpty())
      return !agora.isBefore(conexaoCriadaEm.plusSeconds(86400))
          ? Optional.of(Lembrete.PRIMEIRA_MENSAGEM)
          : Optional.empty();
    UltimaMensagem mensagem = ultima.get();
    return !mensagem.autor().equals(eu) && !agora.isBefore(mensagem.em().plusSeconds(172800))
        ? Optional.of(Lembrete.SUA_VEZ)
        : Optional.empty();
  }
}
