package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.MensagemDaConexao;
import bipotheking.net.duora.conexao.dominio.TipoDeMensagemDaConexao;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.texto.Links;
import bipotheking.net.duora.texto.SegmentoVisao;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Conteúdo materializado dentro da transação autorizada, sem entidade nem autor público. */
public record MensagemDaConexaoVisao(
    UUID id,
    long seq,
    boolean minha,
    TipoDeMensagemDaConexao tipo,
    List<SegmentoVisao> segmentos,
    Optional<String> encontroId,
    Instant criadaEm) {

  public MensagemDaConexaoVisao {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(tipo, "tipo");
    segmentos = List.copyOf(segmentos);
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(criadaEm, "criadaEm");
  }

  public static MensagemDaConexaoVisao de(MensagemDaConexao mensagem, ContaId leitor) {
    List<SegmentoVisao> segmentos =
        mensagem
            .texto()
            .map(texto -> Links.segmentar(texto).stream().map(SegmentoVisao::de).toList())
            .orElseGet(List::of);
    return new MensagemDaConexaoVisao(
        mensagem.id(),
        mensagem.seq(),
        mensagem.autor().equals(leitor),
        mensagem.tipo(),
        segmentos,
        mensagem.encontroId(),
        mensagem.criadaEm());
  }

  @Override
  public String toString() {
    return "MensagemDaConexaoVisao[id=" + id + ", seq=" + seq + ", tipo=" + tipo + "]";
  }
}
