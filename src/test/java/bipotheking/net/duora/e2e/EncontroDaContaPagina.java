package bipotheking.net.duora.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/** Observa o transporte real sem interceptar respostas nem criar o cookie do terraço legado. */
final class EncontroDaContaPagina {

  private final TerracoPagina cenario;
  private final List<String> pedidos = new ArrayList<>();

  EncontroDaContaPagina(TerracoPagina cenario) {
    this.cenario = cenario;
    cenario
        .page()
        .onRequest(pedido -> {
          String caminho = URI.create(pedido.url()).getPath();
          if (caminho.startsWith("/api/")) pedidos.add(pedido.method() + " " + caminho);
        });
  }

  TerracoPagina abrir(String raiz) {
    return cenario.abrir(raiz + "encontro");
  }

  /** A autenticação usa só a sessão da conta: nenhuma leitura, criação ou entrada anônima. */
  void semTransporteLegado() {
    assertThat(pedidos)
        .as("pedidos da jornada sem API nem assento anônimos")
        .noneMatch(pedido -> pedido.matches("(?:GET|POST) /api/salas?(?:/.*)?"))
        .noneMatch(pedido -> pedido.matches("POST /api/encontros/[^/]+/assento"));
    assertThat(cenario.page().context().cookies())
        .as("cookies do navegador sem assento legado")
        .extracting(cookie -> cookie.name)
        .doesNotContain("duora_assento");
  }
}
