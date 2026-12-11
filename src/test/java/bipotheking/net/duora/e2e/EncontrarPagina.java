package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Page Object das telas de encontrar (Encontrar alguém, Na fila, Criar convite e Convite): fala com
 * a página só por papéis, rótulos e textos. A Etapa 5 parte dele para as jornadas do encontro.
 */
final class EncontrarPagina {

  private static final Pattern LINK_DO_CONVITE_PRIVADO = Pattern.compile("/convite#convite=.+");

  private final TerracoPagina terraco;

  private EncontrarPagina(TerracoPagina terraco) {
    this.terraco = terraco;
  }

  static EncontrarPagina de(TerracoPagina terraco) {
    return new EncontrarPagina(terraco);
  }

  Page page() {
    return terraco.page();
  }

  /** A tela Encontrar alguém, já carregada. */
  EncontrarPagina abrir(String raiz) {
    page().navigate(raiz + "encontrar");
    assertThat(titulo("Encontrar alguém")).isVisible();
    return this;
  }

  Locator botaoEntrarNaFila() {
    return terraco.botao("Entrar na fila");
  }

  /** "Entrar na fila" e a espera da tela Na fila. */
  void entrarNaFilaPublica() {
    botaoEntrarNaFila().click();
    assertThat(titulo("Na fila")).isVisible();
  }

  /**
   * "Entrar na fila" de quem já tem par esperando. O ciclo pode levar ao encontro antes de a tela
   * Na fila ser vista, então ela não é exigida.
   */
  void entrarNaFilaComParEsperando() {
    botaoEntrarNaFila().click();
  }

  /** A região viva com o estado da fila. */
  Locator estado() {
    return page()
        .getByRole(
            AriaRole.STATUS, new Page.GetByRoleOptions().setName("Estado da fila").setExact(true));
  }

  String textoDoEstado() {
    return estado().innerText().strip();
  }

  /** "Sair da fila", sem diálogo. */
  void sairDaFila() {
    terraco.botao("Sair da fila").click();
  }

  /**
   * Da tela Encontrar alguém, cria o convite privado no cenário de nome dado (nulo: sorteio) e
   * devolve o link que o painel do terraço mostra. Com um cenário só, a tela não oferece escolha.
   */
  String criarConvite(@Nullable String cenario) {
    page()
        .getByRole(
            AriaRole.LINK, new Page.GetByRoleOptions().setName("Criar convite").setExact(true))
        .click();
    assertThat(titulo("Criar convite")).isVisible();
    if (cenario != null) {
      Locator opcao =
          page()
              .getByRole(
                  AriaRole.RADIO, new Page.GetByRoleOptions().setName(cenario).setExact(true));
      Locator unico = page().getByText("Cenário: " + cenario + ".", exato());
      // Espera a tela decidir entre a lista de cenários e o cenário único antes de escolher.
      assertThat(opcao.or(unico)).isVisible();
      if (opcao.isVisible()) {
        opcao.check();
      }
    }
    terraco.botao("Criar convite").click();
    Locator link = page().getByLabel("Link para a outra pessoa");
    assertThat(link).hasValue(LINK_DO_CONVITE_PRIVADO);
    return link.inputValue();
  }

  /** Abre o link do convite (com ou sem sessão) e espera a tela do convite. */
  EncontrarPagina abrirConvite(String link) {
    page().navigate(link);
    assertThat(titulo("Convite para um encontro")).isVisible();
    return this;
  }

  void entrarNoEncontro() {
    terraco.botao("Entrar no encontro").click();
  }

  /** A linha dos horários de pico; só aparece com amostra suficiente. */
  Locator horariosComMaisGente() {
    return page().getByText(Pattern.compile("^Horários com mais gente"));
  }

  private static Page.GetByTextOptions exato() {
    return new Page.GetByTextOptions().setExact(true);
  }

  private Locator titulo(String nome) {
    return page()
        .getByRole(
            AriaRole.HEADING, new Page.GetByRoleOptions().setName(nome).setExact(true).setLevel(1));
  }
}
