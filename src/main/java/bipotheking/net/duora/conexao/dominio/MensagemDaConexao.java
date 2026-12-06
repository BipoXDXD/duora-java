package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Mensagem imutável; um convite histórico pode ter perdido o encontro de origem. */
public record MensagemDaConexao(
    UUID id,
    UUID conexaoId,
    long seq,
    ContaId autor,
    TipoDeMensagemDaConexao tipo,
    Optional<String> texto,
    Optional<String> encontroId,
    Instant criadaEm) {

  public MensagemDaConexao {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(conexaoId, "conexaoId");
    Objects.requireNonNull(autor, "autor");
    Objects.requireNonNull(tipo, "tipo");
    Objects.requireNonNull(texto, "texto");
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(criadaEm, "criadaEm");
    if (seq <= 0) {
      throw new IllegalArgumentException("A sequência precisa ter sido atribuída pelo banco");
    }
    if (tipo == TipoDeMensagemDaConexao.TEXTO) {
      String conteudo = texto.orElseThrow(() -> new IllegalArgumentException("Texto ausente"));
      int tamanho = conteudo.codePointCount(0, conteudo.length());
      if (tamanho < 1 || tamanho > 1000 || encontroId.isPresent()) {
        throw new IllegalArgumentException("Mensagem de texto inválida");
      }
    } else if (texto.isPresent()) {
      throw new IllegalArgumentException("Convite não contém texto");
    }
  }

  @Override
  public String toString() {
    return "MensagemDaConexao[id="
        + id
        + ", conexaoId="
        + conexaoId
        + ", seq="
        + seq
        + ", tipo="
        + tipo
        + "]";
  }
}
