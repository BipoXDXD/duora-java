package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Cenarios.ANA;
import static bipotheking.net.duora.e2e.Cenarios.BRUNO;
import static bipotheking.net.duora.e2e.Cenarios.raiz;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.CADEIRA;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.FOGUEIRA;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.TOCHA;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.VIOLAO;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C1;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C2;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.L2;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.R1;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.R2;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.BANCO;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.LANTERNA;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.MANTA;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.TELESCOPIO;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import bipotheking.net.duora.e2e.NavegadorExtension.ComWebGLDeterministico;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Clock;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.assertions.LocatorAssertions;
import com.microsoft.playwright.options.ReducedMotion;
import com.microsoft.playwright.options.RequestOptions;
import com.microsoft.playwright.options.ScreenshotAnimations;
import com.microsoft.playwright.options.ScreenshotCaret;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Captura obrigatória do HEAD no gate {@code ./mvnw -Pvisual verify}, sempre no Chromium com
 * SwiftShader determinístico. A comparação dos 28 PNGs de referência roda depois, em {@code
 * ComparacaoVisualIT}. Grava os estados do {@code terraco} (22) e da {@code praia} (6) em 1440×900
 * e 390×844, com densidade 1 e movimento reduzido.
 */
// Aplicação nova por classe: as salas de um IT não somam com as de outro no limite de 20 salas
// ativas (LimitesSala), que é de produção e não muda nos testes.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(NavegadorExtension.class)
@ComWebGLDeterministico
class VisualIT {

  /** O sinal dura 20 s no servidor; a folga cobre o recuo do polling até a visão sem ele. */
  private static final double ESPERA_FIM_DO_SINAL_MS = 45_000;

  /**
   * Carrega as três faces dos {@code @font-face} do app, mesmo as que o estado ainda não usa, e
   * devolve as que o navegador não encontrou. Um arquivo que não baixa rejeita a promessa.
   */
  private static final String CARREGAR_FONTES =
      """
      () => Promise.all([
          '400 1em "Atkinson Hyperlegible Next"',
          '600 1em "Atkinson Hyperlegible Next"',
          '600 1em "Fraunces"',
        ].map((fonte) => document.fonts.load(fonte).then((faces) => (faces.length ? null : fonte))))
        .then((faltando) => faltando.filter(Boolean))
      """;

  /**
   * Pronto para a captura: imagens, céu pintado e motor 3D prontos (fontes vêm de CARREGAR_FONTES).
   */
  private static final String PRONTO =
      """
      () => Array.from(document.images).every((img) => img.complete)
        && document.querySelector(".app.ceu-pintado") !== null
        && document.querySelector("[data-cena-pronta='true']") !== null
        && Array.from(document.querySelectorAll("canvas[data-assets-pendentes]"))
          .every((canvas) => canvas.dataset.assetsPendentes === "0")
      """;

  @Value("${local.server.port}")
  private int porta;

  @BeforeAll
  static void exigeChromium() {
    assertEquals("chromium", Navegador.NOME, "o gate visual histórico exige Chromium");
  }

  @ParameterizedTest(name = "{0}x{1}")
  @CsvSource({"1440, 900", "390, 844"})
  void capturaOsEstadosDoTerraco(int largura, int altura, Participantes participantes)
      throws IOException {
    Path saida =
        Files.createDirectories(
            Path.of(System.getProperty("visual.saida", "target/visual-capturas")));
    Capturas capturas = new Capturas(saida, largura, altura);
    TerracoPagina ana =
        participantes.novo(largura, altura, ReducedMotion.REDUCE, capturas::observar);
    TerracoPagina bruno =
        participantes.novo(largura, altura, ReducedMotion.REDUCE, capturas::observar);
    TempoDaCaptura tempoAna = new TempoDaCaptura(ana.page());
    TempoDaCaptura tempoBruno = new TempoDaCaptura(bruno.page());

    ana.abrir(raiz(porta));
    assertThat(ana.botao("Criar terraço")).isVisible();
    capturas.gravar(ana, "entrada");

    ana.criarTerraco(ANA);
    String convite = ana.linkDoConvite();
    bruno.abrir(convite);
    assertThat(bruno.botao("Entrar no terraço")).isVisible();
    capturas.gravar(bruno, "entrada-convite");
    capturas.gravar(ana, "convite");

    bruno.entrarNoTerraco(BRUNO);
    assertThat(ana.itemDoInventario(TELESCOPIO)).isVisible();
    assertThat(bruno.itemDoInventario(BANCO)).isVisible();
    capturas.gravar(ana, "montagem");
    tempoAna.pausar();
    tempoBruno.pausar();

    ana.selecionar(TELESCOPIO);
    assertThat(ana.lugarLivre(TELESCOPIO, C1)).isVisible();
    capturas.gravar(ana, "selecionando");

    // Uma peça por vez, cada uma vista pelo outro antes da seguinte.
    ana.lugarLivre(TELESCOPIO, C1).click();
    assertThat(ana.pecaNoTerraco(TELESCOPIO, ANA, C1)).isVisible();
    tempoBruno.avancar(2_000);
    assertThat(bruno.pecaNoTerraco(TELESCOPIO, ANA, C1)).isVisible();
    bruno.colocar(BANCO, C2, BRUNO);
    tempoAna.avancar(2_000);
    assertThat(ana.pecaNoTerraco(BANCO, BRUNO, C2)).isVisible();
    ana.colocar(MANTA, L2, ANA);
    tempoBruno.avancar(2_000);
    assertThat(bruno.pecaNoTerraco(MANTA, ANA, L2)).isVisible();
    bruno.colocar(LANTERNA, R2, BRUNO);
    tempoAna.avancar(2_000);
    assertThat(ana.pecaNoTerraco(LANTERNA, BRUNO, R2)).isVisible();
    capturas.gravar(ana, "com-pecas", "banco", "lanterna");

    // Aos 5 s de Bruno, o telescópio já perdeu o destaque, mas a manta ainda o tem.
    tempoBruno.avancar(1_000);
    bruno.pecaNoTerraco(MANTA, ANA, L2).click();
    assertThat(bruno.destinoSugerivel(MANTA, R1)).isVisible();
    capturas.gravar(bruno, "sugerindo", "manta");
    // Aos 5 s de Ana, acaba o destaque do banco. O próximo polling recebe o sinal aos 6 s,
    // ainda dentro dos 2,4 s do destaque da lanterna, que começou aos 4 s.
    tempoAna.avancar(1_000);
    bruno.destinoSugerivel(MANTA, R1).click();
    assertThat(bruno.pecaNoTerraco(MANTA, ANA, L2)).hasAttribute("data-sinalizada", "true");
    tempoAna.avancar(1_000);
    Locator manta = ana.pecaNoTerraco(MANTA, ANA, L2);
    assertThat(manta).hasAttribute("data-sinalizada", "true");
    capturas.gravar(ana, "sinal", "lanterna");
    tempoAna.retomar();
    tempoBruno.retomar();

    // O sinal expira em 20 s: esperar o fim dele tira o relógio das capturas seguintes.
    assertThat(manta)
        .not()
        .hasAttribute(
            "data-sinalizada",
            "true",
            new LocatorAssertions.HasAttributeOptions().setTimeout(ESPERA_FIM_DO_SINAL_MS));
    // Em sugerindo, a captura foi em bruno; registramos bruno no mapa de observação antes ou
    // usamos capturas separado se necessário; acima sugerindo usou bruno sem assets pendentes.
    ana.botaoSair().click();
    assertThat(ana.confirmacaoDeSaida()).isVisible();
    capturas.gravar(ana, "confirmar-saida");
    ana.botaoContinuarNoTerraco().click();
    assertThat(ana.confirmacaoDeSaida()).hasCount(0);

    ana.confirmar();
    bruno.botaoPronto().click();
    var limiteMomento = new LocatorAssertions.HasAttributeOptions().setTimeout(20_000);
    assertThat(bruno.app()).hasAttribute("data-momento", "noite", limiteMomento);
    assertThat(ana.app()).hasAttribute("data-momento", "noite", limiteMomento);
    assertThat(ana.tituloDoResultado()).hasText(Pattern.compile(".+"));
    assertThat(ana.page().locator("#resultado-texto")).containsText("lado esquerdo");
    capturas.gravar(ana, "revelado");

    ana.sairDoTerraco();
    assertThat(bruno.tituloEncerrado()).isVisible();
    capturas.gravar(bruno, "encerrado");
  }

  @ParameterizedTest(name = "{0}x{1}")
  @CsvSource({"1440, 900", "390, 844"})
  void capturaOsEstadosDaPraia(int largura, int altura, Participantes participantes)
      throws IOException {
    Path saida =
        Files.createDirectories(
            Path.of(System.getProperty("visual.saida", "target/visual-capturas")));
    Capturas capturas = new Capturas(saida, largura, altura);
    TerracoPagina baseAna =
        participantes.novo(largura, altura, ReducedMotion.REDUCE, capturas::observar);
    TerracoPagina baseBruno = participantes.novo(largura, altura, ReducedMotion.REDUCE);
    TempoDaCaptura tempoAna = new TempoDaCaptura(baseAna.page());
    TempoDaCaptura tempoBruno = new TempoDaCaptura(baseBruno.page());

    APIResponse criada =
        baseAna
            .page()
            .context()
            .request()
            .post(
                raiz(porta) + "api/salas",
                RequestOptions.create()
                    .setHeader("X-Duora", "1")
                    .setData(Map.of("apelido", ANA, "cenario", "praia")));
    assertEquals(201, criada.status());
    criada.dispose();

    baseAna.abrir(raiz(porta) + "?cenario=praia");
    capturas.aguardarCena(baseAna);
    String convite = baseAna.linkDoConvite();
    baseBruno.abrir(convite).entrarNoTerraco(BRUNO);

    PraiaPagina ana = PraiaPagina.de(baseAna);
    PraiaPagina bruno = PraiaPagina.de(baseBruno);
    assertThat(ana.itemDoInventario(CADEIRA)).isVisible();
    assertThat(bruno.itemDoInventario(FOGUEIRA)).isVisible();
    capturas.gravar(baseAna, "praia-montagem");

    tempoAna.pausar();
    tempoBruno.pausar();

    ana.colocar(CADEIRA, C1, ANA);
    tempoBruno.avancar(2_000);
    assertThat(bruno.pecaNaPraia(CADEIRA, ANA, C1)).isVisible();
    bruno.colocar(FOGUEIRA, C2, BRUNO);
    tempoAna.avancar(2_000);
    assertThat(ana.pecaNaPraia(FOGUEIRA, BRUNO, C2)).isVisible();
    ana.colocar(VIOLAO, L2, ANA);
    tempoBruno.avancar(2_000);
    assertThat(bruno.pecaNaPraia(VIOLAO, ANA, L2)).isVisible();
    bruno.colocar(TOCHA, R2, BRUNO);
    tempoAna.avancar(2_000);
    assertThat(ana.pecaNaPraia(TOCHA, BRUNO, R2)).isVisible();
    capturas.gravar(baseAna, "praia-com-pecas", "fogueira", "tocha");

    tempoAna.retomar();
    tempoBruno.retomar();
    assertThat(baseAna.page().locator(".peca[data-destaque=\"true\"]")).hasCount(0);

    ana.confirmar();
    bruno.botaoPronto().click();
    var limiteMomento = new LocatorAssertions.HasAttributeOptions().setTimeout(20_000);
    assertThat(baseBruno.app()).hasAttribute("data-momento", "noite", limiteMomento);
    assertThat(baseAna.app()).hasAttribute("data-momento", "noite", limiteMomento);
    assertThat(baseAna.tituloDoResultado()).hasText(Pattern.compile(".+"));
    capturas.gravar(baseAna, "praia-revelado");
  }

  /** Controla o tempo dos estados transitórios, mantendo as consultas e os callbacks reais. */
  private static final class TempoDaCaptura {

    private final Page pagina;
    private final Clock relogio;
    private final Set<Request> consultas = new HashSet<>();
    private final long pausa;

    TempoDaCaptura(Page pagina) {
      this.pagina = pagina;
      relogio = pagina.clock();
      long inicio = System.currentTimeMillis();
      pausa = inicio + 3_600_000;
      // Antes da navegação, para que nenhum temporizador do app escape ao relógio instalado.
      // O carregamento flui normalmente; só pausamos quando os dois já veem a montagem vazia.
      relogio.install(new Clock.InstallOptions().setTime(inicio));
      pagina.onRequest(requisicao -> {
        if ("GET".equals(requisicao.method())
            && "/api/sala".equals(URI.create(requisicao.url()).getPath())) {
          consultas.add(requisicao);
        }
      });
      pagina.onRequestFinished(consultas::remove);
      pagina.onRequestFailed(consultas::remove);
    }

    void pausar() {
      relogio.pauseAt(pausa);
      aguardarConsultas();
    }

    void avancar(long milissegundos) {
      // Como reabrir a aba: os vencidos disparam no destino, uma vez. O GET não ganha resposta
      // falsa nem nova cadência: continua sendo o polling de 2 s do produto.
      relogio.fastForward(milissegundos);
      aguardarConsultas();
    }

    void retomar() {
      relogio.resume();
    }

    private void aguardarConsultas() {
      // Drena o GET já iniciado e suas microtarefas antes da próxima ação no servidor.
      pagina.evaluate("() => Promise.resolve()");
      pagina.waitForCondition(consultas::isEmpty);
      pagina.evaluate("() => Promise.resolve()");
    }
  }

  /** Grava cada estado num tamanho, com a página parada e o link do convite mascarado. */
  private static final class Capturas {

    private final Path saida;
    private final int largura;
    private final int altura;
    private final Set<Request> modelosEmVoo = ConcurrentHashMap.newKeySet();

    Capturas(Path saida, int largura, int altura) {
      this.saida = saida;
      this.largura = largura;
      this.altura = altura;
    }

    void observar(Page page) {
      page.addInitScript(
          "(() => {"
              + " const aplicar = () => {"
              + "   if (document.documentElement) document.documentElement.dataset.qualidade3d = 'completa';"
              + " };"
              + " aplicar();"
              + " document.addEventListener('readystatechange', aplicar);"
              + "})();");
      page.onRequest(req -> {
        String url = req.url();
        if (url.endsWith(".glb")
            || url.startsWith("blob:")
            || (url.contains("/texturas/") && url.endsWith(".webp"))) {
          modelosEmVoo.add(req);
        }
      });
      page.onRequestFinished(modelosEmVoo::remove);
      page.onRequestFailed(modelosEmVoo::remove);
    }

    void aguardarCena(TerracoPagina pagina) {
      Page page = pagina.page();
      page.waitForFunction(PRONTO, null, new Page.WaitForFunctionOptions().setTimeout(45_000));
      page.waitForCondition(modelosEmVoo::isEmpty);
    }

    void gravar(TerracoPagina pagina, String estado, String... destaques) {
      Page page = pagina.page();
      Object faltando = page.evaluate(CARREGAR_FONTES);
      if (!(faltando instanceof List<?> lista) || !lista.isEmpty()) {
        throw new IllegalStateException("faces sem @font-face na página: " + faltando);
      }
      page.waitForFunction(PRONTO);
      page.waitForCondition(modelosEmVoo::isEmpty);
      // Drena microtasks e macrotasks do GLTFLoader (que decodifica texturas via Image/Blob antes
      // de
      // chamar solicitarRender) sem depender de timers que podem estar pausados pelo Clock.
      page.evaluate(
          """
          () => new Promise((resolve) => {
            const canal = new MessageChannel();
            canal.port1.onmessage = () => resolve();
            canal.port2.postMessage(null);
          })
          """);
      assertThat(page.locator(".peca[data-destaque=\"true\"]")).hasCount(destaques.length);
      for (String peca : destaques) {
        assertThat(page.locator(".peca[data-peca=\"" + peca + "\"]"))
            .hasAttribute("data-destaque", "true");
      }
      page.screenshot(
          new Page.ScreenshotOptions()
              .setFullPage(true)
              .setAnimations(ScreenshotAnimations.DISABLED)
              .setCaret(ScreenshotCaret.HIDE)
              // O token do convite muda a cada execução.
              .setMask(List.of(page.getByLabel("Link para a outra pessoa")))
              .setPath(saida.resolve(estado + "-" + largura + "x" + altura + ".png")));
    }
  }
}
