package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Page Object do terraço: fala com a página só por papéis e rótulos acessíveis. */
final class TerracoPagina {

  interface PecaDoCenario {
    String nome();

    String artigo();
  }

  enum Peca implements PecaDoCenario {
    TELESCOPIO("Telescópio", "o telescópio"),
    MANTA("Manta", "a manta"),
    RADIO("Rádio", "o rádio"),
    BANCO("Banco", "o banco"),
    LANTERNA("Lanterna", "a lanterna"),
    GARRAFA("Garrafa térmica", "a garrafa térmica");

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

  enum Lugar {
    C1("centro, à esquerda"),
    C2("centro, à direita"),
    L1("fundo, à esquerda"),
    L2("frente, à esquerda"),
    R1("fundo, à direita"),
    R2("frente, à direita");

    final String nome;

    Lugar(String nome) {
      this.nome = nome;
    }
  }

  private static final Path CAPTURAS = Path.of("target", "e2e-capturas");
  private static final int[][] TAMANHOS = {{1440, 900}, {390, 844}};

  private final Page page;

  TerracoPagina(Page page) {
    this.page = page;
  }

  Page page() {
    return page;
  }

  TerracoPagina abrir(String url) {
    page.navigate(url);
    return this;
  }

  void criarTerraco(String apelido) {
    enviarApelido(apelido, "Criar terraço");
  }

  void entrarNoTerraco(String apelido) {
    enviarApelido(apelido, "Entrar no terraço");
  }

  private void enviarApelido(String apelido, String acao) {
    page.getByLabel("Seu apelido").fill(apelido);
    botao(acao).click();
  }

  /** Espera o servidor preencher o link do convite: só então a tela do convite está completa. */
  void esperarLinkDoConvite() {
    assertThat(campoDoConvite()).hasValue(Pattern.compile("/#convite=.+"));
  }

  /** Lê o link do campo somente leitura, esperando o servidor preenchê-lo. */
  String linkDoConvite() {
    esperarLinkDoConvite();
    return campoDoConvite().inputValue();
  }

  private Locator campoDoConvite() {
    return page.getByLabel("Link para a outra pessoa");
  }

  /** A linha do parceiro na lista de quem está no terraço. */
  Locator parceiro(String apelido) {
    return page.getByRole(AriaRole.LISTITEM)
        .filter(
            new Locator.FilterOptions()
                .setHasText(Pattern.compile("^" + literal(apelido) + "( · sem sinal)?$")));
  }

  boolean temPecaNoInventario(PecaDoCenario peca) {
    return itemDoInventario(peca).count() > 0;
  }

  PecaDoCenario pecaObrigatoriaDoInventario() {
    for (PecaDoCenario candidata :
        java.util.List.of(
            Peca.TELESCOPIO, Peca.BANCO, PraiaPagina.Peca.CADEIRA, PraiaPagina.Peca.FOGUEIRA)) {
      if (temPecaNoInventario(candidata)) {
        return candidata;
      }
    }
    throw new AssertionError("Nenhuma peça obrigatória encontrada no inventário");
  }

  static Lugar lugarPadraoPara(PecaDoCenario peca) {
    return (peca == Peca.TELESCOPIO || peca == PraiaPagina.Peca.CADEIRA) ? Lugar.C1 : Lugar.C2;
  }

  Locator itemDoInventario(Peca peca) {
    return itemDoInventario((PecaDoCenario) peca);
  }

  Locator itemDoInventario(PecaDoCenario peca) {
    return page.getByRole(AriaRole.REGION, new Page.GetByRoleOptions().setName("Suas peças"))
        .getByRole(
            AriaRole.BUTTON,
            new Locator.GetByRoleOptions().setName(Pattern.compile("^" + literal(peca.nome()))));
  }

  /** A sua lanterna na abertura: tocá-la conta o seu toque. */
  Locator botaoDaLanterna() {
    return botao("Acender sua lanterna");
  }

  /** A luz das lanternas acesas na abertura (decorativa: só pelo {@code data-efeito}). */
  Locator luzDasLanternas() {
    return page.locator("[data-lanterna] [data-efeito=brilho]");
  }

  /** Os dois tocam a lanterna e as lanternas acendem: o inventário aparece para os dois. */
  static void passarAbertura(TerracoPagina ana, TerracoPagina bruno) {
    ana.botaoDaLanterna().click();
    bruno.botaoDaLanterna().click();
    assertThat(ana.itemDoInventario(Peca.TELESCOPIO)).isVisible();
    assertThat(bruno.itemDoInventario(Peca.BANCO)).isVisible();
  }

  Locator lugarLivre(Peca peca, Lugar lugar) {
    return lugarLivre((PecaDoCenario) peca, lugar);
  }

  Locator lugarLivre(PecaDoCenario peca, Lugar lugar) {
    return botao("Colocar " + peca.artigo() + ": " + lugar.nome);
  }

  /** Um destino da sugestão para a peça do parceiro (o "Que tal aqui?" na cena). */
  Locator destinoSugerivel(Peca peca, Lugar lugar) {
    return destinoSugerivel((PecaDoCenario) peca, lugar);
  }

  Locator destinoSugerivel(PecaDoCenario peca, Lugar lugar) {
    return botao("Que tal aqui? Sugerir " + peca.artigo() + ": " + lugar.nome);
  }

  /** O aceite, no inventário, da sugestão do parceiro para a peça. */
  Locator botaoMover(Peca peca, Lugar lugar) {
    return botaoMover((PecaDoCenario) peca, lugar);
  }

  Locator botaoMover(PecaDoCenario peca, Lugar lugar) {
    return botao("Mover " + peca.artigo() + ": " + lugar.nome);
  }

  Locator lugarOcupado(Lugar lugar, String dono) {
    return botao(lugar.nome + ", ocupado por " + dono);
  }

  /** A peça desenhada na cena, no lugar dado (vale para as próprias e as do parceiro). */
  Locator pecaNoTerraco(Peca peca, String dono, Lugar lugar) {
    return pecaNaCena(peca, dono, lugar);
  }

  Locator pecaNaCena(PecaDoCenario peca, String dono, Lugar lugar) {
    return page.getByRole(
        AriaRole.BUTTON,
        new Page.GetByRoleOptions()
            .setName(
                Pattern.compile(
                    "^" + literal(peca.nome() + " de " + dono + ", " + lugar.nome) + "(\\.|$)")));
  }

  Locator pecaDeNoTerraco(Peca peca, String dono) {
    return pecaDeNaCena(peca, dono);
  }

  Locator pecaDeNaCena(PecaDoCenario peca, String dono) {
    return page.getByRole(
        AriaRole.BUTTON,
        new Page.GetByRoleOptions()
            .setName(Pattern.compile("^" + literal(peca.nome() + " de " + dono + ", "))));
  }

  /** Escolhe a peça no inventário e depois o lugar na cena; espera a cena confirmar. */
  void colocar(Peca peca, Lugar lugar, String dono) {
    colocar((PecaDoCenario) peca, lugar, dono);
  }

  void colocar(PecaDoCenario peca, Lugar lugar, String dono) {
    selecionar(peca);
    lugarLivre(peca, lugar).click();
    assertThat(pecaNaCena(peca, dono, lugar)).isVisible();
  }

  void selecionar(Peca peca) {
    selecionar((PecaDoCenario) peca);
  }

  void selecionar(PecaDoCenario peca) {
    itemDoInventario(peca).click();
    assertThat(itemDoInventario(peca)).hasAttribute("aria-pressed", "true");
  }

  Locator botaoPronto() {
    return botao("Pronto para olhar o céu");
  }

  Locator botaoVoltarAAjustar() {
    return botao("Voltar a ajustar");
  }

  void confirmar() {
    botaoPronto().click();
    assertThat(botaoVoltarAAjustar()).isVisible();
  }

  Locator app() {
    return page.locator(".app");
  }

  Locator tituloDoResultado() {
    return page.locator("#resultado-titulo");
  }

  Locator aviso() {
    return page.getByRole(AriaRole.STATUS);
  }

  /** Os três títulos do fim: quem saiu, quem ficou e o terraço que expirou ou sumiu. */
  Locator tituloEncerrado() {
    return page.getByRole(
        AriaRole.HEADING,
        new Page.GetByRoleOptions()
            .setName(
                Pattern.compile("^(Terraço encerrado|Você saiu do terraço|O encontro terminou)$")));
  }

  /** Na noite revelada, pede ao outro para voltar à montagem. */
  void pedirAjuste() {
    botao("Pedir para ajustar").click();
  }

  /** Aceita o pedido do outro: os dois voltam à montagem. */
  void aceitarAjuste() {
    botao("Aceitar o ajuste").click();
  }

  /** Recusa o pedido do outro: a noite continua. */
  void recusarAjuste() {
    botao("Agora não").click();
  }

  Locator botaoSair() {
    return botao("Sair");
  }

  Locator botaoContinuarNoTerraco() {
    return botao("Continuar no terraço");
  }

  /** O bloco que pede confirmação antes de encerrar; o nome vem do texto do aviso. */
  Locator confirmacaoDeSaida() {
    return page.getByRole(
        AriaRole.GROUP,
        new Page.GetByRoleOptions().setName(Pattern.compile("^Isso encerra o terraço")));
  }

  /**
   * "Sair" e depois a confirmação: "Encerrar para as duas pessoas" com par, "Encerrar o terraço"
   * enquanto espera o convite, ou "Sair agora" no fluxo autenticado da conta.
   */
  void sairDoTerraco() {
    botaoSair().click();
    page.getByRole(
            AriaRole.BUTTON,
            new Page.GetByRoleOptions()
                .setName(
                    Pattern.compile(
                        "^(?:Encerrar (?:para as duas pessoas|o terraço)|Sair agora)$")))
        .click();
  }

  /**
   * Só Tab: avança o foco até o alvo, com limite para não girar para sempre. Antes, desfaz a
   * seleção que um clique anterior deixou: quando o Tab passa do último controle e o foco volta ao
   * documento, o Firefox recomeça a partir dela, e não do topo. Num navegador com interface, o Tab
   * passaria pela barra de endereço e voltaria ao topo; no headless, giraria só entre os controles
   * depois do clique.
   */
  void tabularAte(Locator alvo) {
    page.evaluate("() => window.getSelection()?.removeAllRanges()");
    if (alvo.evaluate("el => el === document.activeElement").equals(Boolean.TRUE)) {
      if (!alvo.evaluate("el => el.matches(':focus-visible')").equals(Boolean.TRUE)) {
        page.keyboard().press(Navegador.TAB);
        page.keyboard().press("Shift+" + Navegador.TAB);
      }
      if (alvo.evaluate("el => el === document.activeElement").equals(Boolean.TRUE)) {
        return;
      }
    }
    for (int i = 0; i < 40; i++) {
      page.keyboard().press(Navegador.TAB);
      if (alvo.evaluate("el => el === document.activeElement").equals(Boolean.TRUE)) {
        return;
      }
    }
    throw new AssertionError("O Tab não chegou ao alvo em 40 passos.");
  }

  Locator botao(String nome) {
    return page.getByRole(
        AriaRole.BUTTON, new Page.GetByRoleOptions().setName(nome).setExact(true));
  }

  /** Escapa para regex JS: o Playwright repassa o padrão ao navegador, que não entende \Q…\E. */
  private static String literal(String texto) {
    return texto.replaceAll("[\\\\^$.|?*+()\\[\\]{}]", "\\\\$0");
  }

  /** Captura para inspeção visual nos dois tamanhos; não é assertion. */
  void capturar(String nome) {
    var original = page.viewportSize();
    for (int[] tamanho : TAMANHOS) {
      page.setViewportSize(tamanho[0], tamanho[1]);
      page.screenshot(
          new Page.ScreenshotOptions()
              .setFullPage(true)
              .setPath(CAPTURAS.resolve(nome + "-" + tamanho[0] + "x" + tamanho[1] + ".png")));
    }
    page.setViewportSize(original.width, original.height);
  }
}
