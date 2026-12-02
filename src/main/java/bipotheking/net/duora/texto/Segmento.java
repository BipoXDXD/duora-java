package bipotheking.net.duora.texto;

import java.util.Objects;

/** Trecho de uma mensagem já segmentada entre texto puro e link seguro. */
public sealed interface Segmento {

  record Texto(String texto) implements Segmento {
    public Texto {
      Objects.requireNonNull(texto);
    }
  }

  record Link(String url, String dominio) implements Segmento {
    public Link {
      Objects.requireNonNull(url);
      Objects.requireNonNull(dominio);
    }
  }
}
