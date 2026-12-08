package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import bipotheking.net.duora.e2e.TerracoPagina.Lugar;
import bipotheking.net.duora.e2e.TerracoPagina.PecaDoCenario;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

/** Page Object da praia: reutiliza {@link TerracoPagina} com as peças e textos de {@code praia}. */
final class PraiaPagina {

  static final String NOME_CENARIO = "O Pôr do Sol Vermelho";

  enum Peca implements PecaDoCenario {
    CADEIRA("Cadeira de praia", "a cadeira de praia"),
    GUARDA_SOL("Guarda-sol", "o guarda-sol"),
    VIOLAO("Violão", "o violão"),
    FOGUEIRA("Fogueira", "a fogueira"),
    CESTA("Cesta de piquenique", "a cesta de piquenique"),
    TOCHA("Tocha de bambu", "a tocha de bambu");

    final String nome;
    final String artigo;

    Peca(String nome, String artigo) {
      this.nome = nome;
      this.artigo = artigo;
    }

    @Override
    public String nome() {
      return nome;
    }

    @Override
    public String artigo() {
      return artigo;
    }
  }

  private final TerracoPagina base;

  private PraiaPagina(TerracoPagina base) {
    this.base = base;
  }

  static PraiaPagina de(TerracoPagina base) {
    return new PraiaPagina(base);
  }

  TerracoPagina base() {
    return base;
  }

  Page page() {
    return base.page();
  }

  Locator itemDoInventario(Peca peca) {
    return base.itemDoInventario(peca);
  }

  Locator botaoDaTocha() {
    return base.botao("Acender sua tocha");
  }

  Locator luzDasTochas() {
    return page().locator("[data-lanterna] [data-efeito=brilho]");
  }

  static void passarAbertura(PraiaPagina ana, PraiaPagina bruno) {
    ana.botaoDaTocha().click();
    assertThat(ana.botaoDaTocha()).hasAttribute("aria-pressed", "true");
    bruno.botaoDaTocha().click();
    assertThat(ana.itemDoInventario(Peca.CADEIRA)).isVisible();
    assertThat(bruno.itemDoInventario(Peca.FOGUEIRA)).isVisible();
  }

  Locator lugarLivre(Peca peca, Lugar lugar) {
    return base.lugarLivre(peca, lugar);
  }

  Locator destinoSugerivel(Peca peca, Lugar lugar) {
    return base.destinoSugerivel(peca, lugar);
  }

  Locator botaoMover(Peca peca, Lugar lugar) {
    return base.botaoMover(peca, lugar);
  }

  Locator pecaNaPraia(Peca peca, String dono, Lugar lugar) {
    return base.pecaNaCena(peca, dono, lugar);
  }

  void colocar(Peca peca, Lugar lugar, String dono) {
    base.colocar(peca, lugar, dono);
  }

  void selecionar(Peca peca) {
    base.selecionar(peca);
  }

  Locator botaoPronto() {
    return base.botao("Pronto para ver o pôr do sol");
  }

  Locator botaoRetirar() {
    return base.botao("Tirar da praia");
  }

  void confirmar() {
    botaoPronto().click();
    assertThat(base.botaoVoltarAAjustar()).isVisible();
  }
}
