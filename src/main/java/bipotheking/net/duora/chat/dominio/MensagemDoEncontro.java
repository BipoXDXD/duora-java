package bipotheking.net.duora.chat.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Mensagem persistida no chat de um encontro. */
public record MensagemDoEncontro(
    UUID id,
    long seq,
    UUID encontroId,
    ContaId autor,
    TipoDeMensagem tipo,
    @Nullable String texto,
    @Nullable UUID imagemId,
    boolean sinalizada,
    Instant criadaEm) {

  public MensagemDoEncontro {
    Objects.requireNonNull(id);
    Objects.requireNonNull(encontroId);
    Objects.requireNonNull(autor);
    Objects.requireNonNull(tipo);
    Objects.requireNonNull(criadaEm);
  }
}
