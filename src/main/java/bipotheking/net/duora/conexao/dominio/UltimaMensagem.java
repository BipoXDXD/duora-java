package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Objects;

public record UltimaMensagem(ContaId autor, Instant em) {
  public UltimaMensagem {
    Objects.requireNonNull(autor);
    Objects.requireNonNull(em);
  }
}
