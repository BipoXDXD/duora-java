package bipotheking.net.duora.push;

import bipotheking.net.duora.nucleo.Idioma;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Somente discriminante, referência interna e idioma da conta; navegação e textos fixos pertencem
 * ao cliente.
 */
public record ConteudoDePush(TipoDePush tipo, Optional<UUID> conexaoId, Idioma idioma) {
  public ConteudoDePush {
    Objects.requireNonNull(tipo);
    conexaoId = Objects.requireNonNull(conexaoId);
    Objects.requireNonNull(idioma);
    boolean exigeConexao = tipo == TipoDePush.MENSAGEM || tipo == TipoDePush.CHAMADA;
    if (exigeConexao && conexaoId.isEmpty())
      throw new IllegalArgumentException("Este tipo de aviso exige conexão");
    if (!exigeConexao && conexaoId.isPresent())
      throw new IllegalArgumentException("Este tipo não leva conexão");
  }
}
