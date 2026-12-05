package bipotheking.net.duora.push;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Somente discriminante e referência interna; navegação e textos fixos pertencem ao cliente. */
public record ConteudoDePush(TipoDePush tipo, Optional<UUID> conexaoId) {
  public ConteudoDePush {
    Objects.requireNonNull(tipo);
    conexaoId = Objects.requireNonNull(conexaoId);
    boolean exigeConexao = tipo == TipoDePush.MENSAGEM || tipo == TipoDePush.CHAMADA;
    if (exigeConexao && conexaoId.isEmpty())
      throw new IllegalArgumentException("Este tipo de aviso exige conexão");
    if (!exigeConexao && conexaoId.isPresent())
      throw new IllegalArgumentException("Este tipo não leva conexão");
  }
}
