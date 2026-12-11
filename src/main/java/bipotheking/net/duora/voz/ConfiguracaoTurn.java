package bipotheking.net.duora.voz;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Quem emite as credenciais TURN e se a voz pode ligar sem relay. Segredos vêm de configtree, nunca
 * de argumento ou ambiente; provedor sem os seus valores derruba o boot citando só a propriedade.
 */
@ConfigurationProperties("duora.turn")
public record ConfiguracaoTurn(
    @DefaultValue("nenhum") Provedor provedor,
    boolean somenteRelay,
    @DefaultValue List<String> urls,
    @Nullable String segredo,
    @Nullable Cloudflare cloudflare) {

  private static final int MINIMO_DO_SEGREDO = 32;

  public enum Provedor {
    NENHUM,
    COTURN,
    CLOUDFLARE
  }

  public record Cloudflare(@Nullable String chaveId, @Nullable String token) {
    @Override
    public String toString() {
      return "Cloudflare[chaveId=***, token=***]";
    }
  }

  public ConfiguracaoTurn {
    urls = List.copyOf(urls);
    switch (provedor) {
      case NENHUM -> {}
      case COTURN -> {
        if (segredo == null
            || segredo.isBlank()
            || segredo.codePointCount(0, segredo.length()) < MINIMO_DO_SEGREDO) {
          throw new IllegalArgumentException("duora.turn.segredo exige ao menos 32 caracteres");
        }
        if (urls.isEmpty()) {
          throw new IllegalArgumentException("duora.turn.urls deve informar o servidor TURN");
        }
      }
      case CLOUDFLARE -> {
        exigirValor(
            cloudflare == null ? null : cloudflare.chaveId(), "duora.turn.cloudflare.chave-id");
        exigirValor(cloudflare == null ? null : cloudflare.token(), "duora.turn.cloudflare.token");
      }
    }
  }

  /** Sem provedor, só há voz se a ligação direta for aceita. */
  public boolean vozDisponivel() {
    return !somenteRelay || provedor != Provedor.NENHUM;
  }

  /**
   * Espaço ou quebra de linha no meio também reprova: o cliente HTTP recusaria o cabeçalho com uma
   * exceção que cita o token.
   */
  private static void exigirValor(@Nullable String valor, String propriedade) {
    if (valor == null || valor.isEmpty() || valor.chars().anyMatch(c -> c <= ' ' || c > '~')) {
      throw new IllegalArgumentException(propriedade + " ausente ou com caractere inválido");
    }
  }

  @Override
  public String toString() {
    return "ConfiguracaoTurn[provedor="
        + provedor
        + ", somenteRelay="
        + somenteRelay
        + ", urls="
        + urls.size()
        + ", segredo=***, cloudflare=***]";
  }
}
