package bipotheking.net.duora.texto;

import bipotheking.net.duora.texto.Segmento.Link;
import bipotheking.net.duora.texto.Segmento.Texto;
import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extrai links {@code http}/{@code https} seguros de texto livre, sem preview nem HTML. */
public final class Links {

  private static final int TAMANHO_MAXIMO_URL = 2048;
  private static final String PONTUACAO_FINAL = ".,;:!?";
  private static final Pattern CANDIDATO = Pattern.compile("(?i)https?://\\S+");

  private Links() {}

  public static List<Segmento> segmentar(String texto) {
    Objects.requireNonNull(texto);
    List<Segmento> saida = new ArrayList<>();
    Matcher matcher = CANDIDATO.matcher(texto);
    int cursor = 0;
    while (matcher.find()) {
      String bruto = matcher.group();
      String aparado = apararFinal(bruto);
      Optional<Link> link = validarLink(aparado);
      if (link.isEmpty()) {
        continue;
      }
      if (matcher.start() > cursor) {
        adicionarTexto(saida, texto.substring(cursor, matcher.start()));
      }
      saida.add(link.get());
      cursor = matcher.start() + aparado.length();
    }
    if (cursor < texto.length()) {
      adicionarTexto(saida, texto.substring(cursor));
    }
    return List.copyOf(saida);
  }

  private static void adicionarTexto(List<Segmento> saida, String trecho) {
    if (trecho.isEmpty()) {
      return;
    }
    if (!saida.isEmpty() && saida.getLast() instanceof Texto(String anterior)) {
      saida.set(saida.size() - 1, new Texto(anterior + trecho));
      return;
    }
    saida.add(new Texto(trecho));
  }

  private static String apararFinal(String candidato) {
    String url = candidato;
    while (!url.isEmpty()) {
      char ultimo = url.charAt(url.length() - 1);
      if (PONTUACAO_FINAL.indexOf(ultimo) >= 0) {
        url = url.substring(0, url.length() - 1);
      } else if (ultimo == ')' && desbalanceadoParaFechar(url)) {
        url = url.substring(0, url.length() - 1);
      } else {
        break;
      }
    }
    return url;
  }

  private static boolean desbalanceadoParaFechar(String texto) {
    int saldo = 0;
    for (int i = 0; i < texto.length(); i++) {
      char c = texto.charAt(i);
      if (c == '(') {
        saldo++;
      } else if (c == ')') {
        saldo--;
      }
    }
    return saldo < 0;
  }

  private static Optional<Link> validarLink(String url) {
    if (url.isEmpty() || url.length() > TAMANHO_MAXIMO_URL) {
      return Optional.empty();
    }
    URI uri;
    try {
      uri = new URI(url);
    } catch (URISyntaxException e) {
      return Optional.empty();
    }
    String esquema = uri.getScheme();
    if (esquema == null
        || (!esquema.equalsIgnoreCase("http") && !esquema.equalsIgnoreCase("https"))) {
      return Optional.empty();
    }
    String autoridade = uri.getRawAuthority();
    if (autoridade == null || autoridade.isEmpty()) {
      return Optional.empty();
    }
    if (uri.getRawUserInfo() != null || autoridade.contains("@")) {
      return Optional.empty();
    }
    Optional<String> hostBruto = extrairHost(autoridade);
    if (hostBruto.isEmpty()) {
      return Optional.empty();
    }
    try {
      String ascii =
          IDN.toASCII(hostBruto.get(), IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
      if (ascii.isEmpty() || ascii.startsWith(".") || ascii.endsWith(".") || ascii.contains("..")) {
        return Optional.empty();
      }
      return Optional.of(new Link(url, ascii));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private static Optional<String> extrairHost(String autoridade) {
    if (autoridade.startsWith("[")) {
      return Optional.empty();
    }
    int doisPontos = autoridade.indexOf(':');
    String host = doisPontos < 0 ? autoridade : autoridade.substring(0, doisPontos);
    if (host.isEmpty()) {
      return Optional.empty();
    }
    if (doisPontos >= 0) {
      String portaTexto = autoridade.substring(doisPontos + 1);
      if (portaTexto.isEmpty()) {
        return Optional.empty();
      }
      try {
        int porta = Integer.parseInt(portaTexto);
        if (porta < 1 || porta > 65_535) {
          return Optional.empty();
        }
      } catch (NumberFormatException e) {
        return Optional.empty();
      }
    }
    return Optional.of(host);
  }
}
