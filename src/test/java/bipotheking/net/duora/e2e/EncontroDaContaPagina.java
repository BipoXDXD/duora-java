package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.TerracoPagina.Peca.BANCO;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.TELESCOPIO;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.RequestOptions;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.function.Executable;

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
          if (caminho != null && caminho.startsWith("/api/")) {
            pedidos.add(pedido.method() + " " + caminho);
          }
        });
  }

  TerracoPagina abrir(String raiz) {
    return cenario.abrir(raiz + "encontro");
  }

  /** Cria pela UI autenticada, no cenário dos testes; nenhuma resposta positiva é simulada. */
  String criarConvite(String raiz) {
    return EncontrarPagina.de(cenario).abrir(raiz).criarConvite("Terraço das Estrelas Cadentes");
  }

  String linkDoConvite() {
    Locator campo = cenario.page().getByLabel("Link para a outra pessoa");
    assertThat(campo).hasValue(Pattern.compile("/convite#convite=.+"));
    return campo.inputValue();
  }

  void entrarPorConvite(String convite) {
    EncontrarPagina.de(cenario).abrirConvite(convite).entrarNoEncontro();
  }

  /** Preserva os assentos A/B esperados pelas asserções de composição e foco já existentes. */
  static void entrarEmPar(EncontroDaContaPagina ana, EncontroDaContaPagina bruno, String raiz) {
    String convite = ana.criarConvite(raiz);
    bruno.entrarPorConvite(convite);
    assertThat(ana.cenario.itemDoInventario(TELESCOPIO)).isVisible();
    assertThat(bruno.cenario.itemDoInventario(BANCO)).isVisible();
  }

  Locator tituloEncerrado() {
    return cenario
        .page()
        .getByRole(
            AriaRole.HEADING,
            new Page.GetByRoleOptions().setName("O encontro terminou.").setExact(true));
  }

  /** Libera só o encontro da conta deste contexto, pela saída real e idempotente da aplicação. */
  void encerrar(String raiz) throws Throwable {
    APIResponse resposta =
        cenario
            .page()
            .context()
            .request()
            .post(raiz + "api/encontro/sair", RequestOptions.create().setHeader("X-Duora", "1"));
    LimpezaDeJornada.executar(
        List.of(
            () -> assertThat(resposta.status()).as("saída autenticada da fixture").isEqualTo(204),
            resposta::dispose));
  }

  static List<Executable> limpezas(Collection<EncontroDaContaPagina> paginas, String raiz) {
    return limpezas(paginas, paginas, raiz);
  }

  /**
   * Toda observação ocorre antes da saída; sessão encerrada transfere a saída ao par ainda
   * autenticado.
   */
  static List<Executable> limpezas(
      Collection<EncontroDaContaPagina> observadores,
      Collection<EncontroDaContaPagina> responsaveisPelaSaida,
      String raiz) {
    List<Executable> etapas = new ArrayList<>();
    observadores.forEach(pagina -> etapas.add(pagina::semTransporteLegado));
    responsaveisPelaSaida.forEach(pagina -> etapas.add(() -> pagina.encerrar(raiz)));
    return etapas;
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
