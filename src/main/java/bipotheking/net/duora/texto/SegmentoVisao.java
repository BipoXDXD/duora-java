package bipotheking.net.duora.texto;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Representação JSON de um trecho de mensagem (texto puro ou link). */
public record SegmentoVisao(
    String tipo, String texto, @Nullable String url, @Nullable String dominio) {

  public SegmentoVisao {
    Objects.requireNonNull(tipo);
    Objects.requireNonNull(texto);
  }

  public static SegmentoVisao de(Segmento segmento) {
    return switch (segmento) {
      case Segmento.Texto(String texto) -> new SegmentoVisao("TEXTO", texto, null, null);
      case Segmento.Link(String url, String dominio) ->
          new SegmentoVisao("LINK", url, url, dominio);
    };
  }
}
