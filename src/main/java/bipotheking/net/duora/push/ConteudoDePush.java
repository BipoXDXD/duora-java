package bipotheking.net.duora.push;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Somente discriminante e referência interna; navegação e textos fixos pertencem ao cliente. */
public record ConteudoDePush(TipoDePush tipo, Optional<UUID> conexaoId) {
  public ConteudoDePush {
    Objects.requireNonNull(tipo);
    conexaoId = Objects.requireNonNull(conexaoId);
    if (tipo == TipoDePush.MENSAGEM && conexaoId.isEmpty())
      throw new IllegalArgumentException("Aviso de mensagem exige conexão");
    if (tipo != TipoDePush.MENSAGEM && conexaoId.isPresent())
      throw new IllegalArgumentException("Este tipo não leva conexão");
  }
}
