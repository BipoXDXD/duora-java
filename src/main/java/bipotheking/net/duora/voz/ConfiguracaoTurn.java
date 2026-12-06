package bipotheking.net.duora.voz;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** TURN REST local; o segredo pode vir de configtree, sem valor em argumento ou ambiente. */
@ConfigurationProperties("duora.turn")
public record ConfiguracaoTurn(
    boolean habilitado, @DefaultValue List<String> urls, @Nullable String segredo) {
  public ConfiguracaoTurn {
    urls = List.copyOf(urls);
    if (habilitado) {
      if (segredo == null
          || segredo.isBlank()
          || segredo.codePointCount(0, segredo.length()) < 32) {
        throw new IllegalArgumentException("duora.turn.segredo exige ao menos 32 caracteres");
      }
      if (urls.isEmpty()) {
        throw new IllegalArgumentException("duora.turn.urls deve informar o servidor TURN");
      }
    }
  }

  @Override
  public String toString() {
    return "ConfiguracaoTurn[habilitado=" + habilitado + ", urls=" + urls.size() + ", segredo=***]";
  }
}
