package bipotheking.net.duora.moderacao;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Cópia imutável mínima da mensagem, sem identidade/perfil duplicados nem dependência da fonte. */
public record SnapshotDeMensagem(
    UUID conexaoId,
    UUID mensagemId,
    long seq,
    String tipo,
    Optional<String> texto,
    Optional<String> encontroId,
    Instant criadaEm) {

  public SnapshotDeMensagem {
    Objects.requireNonNull(conexaoId, "conexaoId");
    Objects.requireNonNull(mensagemId, "mensagemId");
    Objects.requireNonNull(tipo, "tipo");
    Objects.requireNonNull(texto, "texto");
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(criadaEm, "criadaEm");
    if (seq < 1) {
      throw new IllegalArgumentException("Sequência de mensagem deve ser positiva");
    }
    if (tipo.equals("TEXTO")) {
      if (texto.isEmpty() || encontroId.isPresent()) {
        throw new IllegalArgumentException("Texto exige conteúdo e não referencia encontro");
      }
      String conteudo = texto.orElseThrow();
      int tamanho = conteudo.codePointCount(0, conteudo.length());
      if (tamanho < 1 || tamanho > 1000) {
        throw new IllegalArgumentException("Texto deve ter entre 1 e 1000 code points");
      }
    } else if (tipo.equals("CONVITE")) {
      if (texto.isPresent()) {
        throw new IllegalArgumentException("Convite não contém texto");
      }
      encontroId.ifPresent(UUID::fromString);
    } else {
      throw new IllegalArgumentException("Tipo de mensagem desconhecido");
    }
  }

  @Override
  public String toString() {
    return "SnapshotDeMensagem[***]";
  }
}
