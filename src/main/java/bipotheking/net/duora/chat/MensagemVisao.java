package bipotheking.net.duora.chat;

import bipotheking.net.duora.chat.dominio.ImagemDoEncontro;
import bipotheking.net.duora.chat.dominio.MensagemDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.texto.Links;
import bipotheking.net.duora.texto.SegmentoVisao;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Visão pública de uma mensagem do encontro para um participante; nunca expõe {@code autor}. */
public record MensagemVisao(
    UUID id,
    long seq,
    boolean minha,
    String tipo,
    List<SegmentoVisao> segmentos,
    @Nullable ImagemVisao imagem,
    Instant criadaEm) {

  public MensagemVisao {
    Objects.requireNonNull(id);
    Objects.requireNonNull(tipo);
    segmentos = List.copyOf(segmentos);
    Objects.requireNonNull(criadaEm);
  }

  public static MensagemVisao de(MensagemDoEncontro mensagem, ContaId leitor) {
    return de(mensagem, leitor, null);
  }

  public static MensagemVisao de(
      MensagemDoEncontro mensagem, ContaId leitor, @Nullable ImagemDoEncontro imagem) {
    Objects.requireNonNull(mensagem);
    Objects.requireNonNull(leitor);
    List<SegmentoVisao> segmentos =
        mensagem.texto() == null
            ? List.of()
            : Links.segmentar(mensagem.texto()).stream().map(SegmentoVisao::de).toList();
    return new MensagemVisao(
        mensagem.id(),
        mensagem.seq(),
        mensagem.autor().equals(leitor),
        mensagem.tipo().name(),
        segmentos,
        imagem == null ? null : ImagemVisao.de(imagem),
        mensagem.criadaEm());
  }
}
