package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Optional;

/** Porta de leitura para validar participação e instante de encerramento de um encontro. */
public interface ParticipacaoEmEncontros {

  /**
   * Devolve o instante de encerramento se {@code conta} participou do encontro já encerrado; vazio
   * se o encontro não existe, ainda está aberto ou a conta não participou dele.
   */
  Optional<Instant> encerradoEmSeParticipou(String encontroId, ContaId conta);
}
