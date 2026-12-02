package bipotheking.net.duora.perfil;

import bipotheking.net.duora.web.Variante;
import java.util.Optional;
import java.util.UUID;

/** O endereço de uma variante de foto na API. */
public final class UrlDaFoto {

  private static final String PREFIXO = "/api/fotos/";

  private UrlDaFoto() {}

  /** {@code /api/fotos/<uuid>/<sufixo>}. */
  public static String de(FotoId foto, Variante variante) {
    return PREFIXO + foto.valor() + "/" + variante.sufixo();
  }

  /** {@code /api/fotos/<uuid>/borrada}. */
  public static String borrada(FotoId foto) {
    return de(foto, Variante.BORRADA);
  }

  /** Extrai o {@link FotoId} quando a URL segue o contrato da variante borrada. */
  public static Optional<FotoId> idDeBorrada(String url) {
    String sufixo = "/" + Variante.BORRADA.sufixo();
    if (url.length() <= PREFIXO.length() + sufixo.length()
        || !url.startsWith(PREFIXO)
        || !url.endsWith(sufixo)) {
      return Optional.empty();
    }
    String bruto = url.substring(PREFIXO.length(), url.length() - sufixo.length());
    try {
      return Optional.of(new FotoId(UUID.fromString(bruto)));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }
}
