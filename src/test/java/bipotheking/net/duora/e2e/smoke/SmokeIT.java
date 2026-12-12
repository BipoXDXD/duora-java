package bipotheking.net.duora.e2e.smoke;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import bipotheking.net.duora.e2e.RegexDoNavegador;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.microsoft.playwright.APIRequest;
import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.assertions.PlaywrightAssertions;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.HttpHeader;
import com.microsoft.playwright.options.RequestOptions;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Smoke e2e contra uma URL alvo ({@code -Psmoke -Dduora.url=...}) usando apenas contas de teste
 * isoladas {@code @teste.duora.invalid} limpas via {@code POST /api/conta/exclusao}.
 */
class SmokeIT {

  private static final Pattern LINK_CONVITE = Pattern.compile("/convite#convite=.+");
  private static final Pattern MAX_AGE_HSTS = Pattern.compile("max-age=(\\d+)");

  private static final String ESPERAR_SERVICE_WORKER =
      """
      async () => {
        const ativo = (async () => {
          const { active } = await navigator.serviceWorker.ready;
          if (active.state === "activated") return;
          await new Promise((pronto) =>
            active.addEventListener("statechange", () => {
              if (active.state === "activated") pronto();
            }));
        })();
        const prazo = new Promise((_, falhar) =>
          setTimeout(() => falhar(new Error("nenhum service worker ativo em 10 s")), 10_000));
        await Promise.race([ativo, prazo]);
      }
      """;

  private static final String SONDA_VOZ_RELAY =
      """
      (() => {
        const estado = { pcs: [] };
        const PcOriginal = window.RTCPeerConnection;
        if (typeof PcOriginal === "function") {
          window.RTCPeerConnection = class extends PcOriginal {
            constructor(config, ...resto) {
              const efetiva = Object.assign({}, config || {}, { iceTransportPolicy: "relay" });
              super(efetiva, ...resto);
              estado.pcs.push(this);
            }
          };
        }
        window.__duoraSmokeVozAmostra = async () => {
          const abertos = estado.pcs.filter((pc) => pc.connectionState !== "closed");
          const pc = abertos.length > 0 ? abertos[abertos.length - 1] : estado.pcs[estado.pcs.length - 1];
          if (!pc) {
            return { selectedPairId: null, localType: null, remoteType: null, packetsReceived: 0, bytesReceived: 0, totalAudioEnergy: 0 };
          }
          const stats = await pc.getStats();
          let selectedPairId = null;
          for (const item of stats.values()) {
            if (item.type === "transport" && item.selectedCandidatePairId) {
              selectedPairId = item.selectedCandidatePairId;
              break;
            }
          }
          let par = selectedPairId ? stats.get(selectedPairId) : null;
          if (!par) {
            for (const item of stats.values()) {
              if (item.type === "candidate-pair" && (item.selected || (item.nominated && item.state === "succeeded"))) {
                par = item;
                selectedPairId = item.id;
                break;
              }
            }
          }
          const localCand = par && par.localCandidateId ? stats.get(par.localCandidateId) : null;
          const remoteCand = par && par.remoteCandidateId ? stats.get(par.remoteCandidateId) : null;
          let packetsReceived = 0;
          let bytesReceived = 0;
          let totalAudioEnergy = 0;
          for (const item of stats.values()) {
            if (item.type === "inbound-rtp" && (item.kind === "audio" || item.mediaType === "audio")) {
              packetsReceived += Number(item.packetsReceived || 0);
              bytesReceived += Number(item.bytesReceived || 0);
              totalAudioEnergy += Number(item.totalAudioEnergy || 0);
            }
          }
          return {
            selectedPairId,
            localType: localCand ? localCand.candidateType : null,
            remoteType: remoteCand ? remoteCand.candidateType : null,
            packetsReceived,
            bytesReceived,
            totalAudioEnergy,
          };
        };
      })();
      """;

  private AmbienteDeSmoke ambiente;
  private Playwright playwright;
  private final List<BrowserContext> contextos = new ArrayList<>();
  private final List<ContaDeSmoke> contas = new ArrayList<>();

  @BeforeAll
  static void configurarTimeouts() {
    PlaywrightAssertions.setDefaultAssertionTimeout(10_000);
  }

  @BeforeEach
  void preparar() {
    ambiente = AmbienteDeSmoke.carregar();
    playwright = Playwright.create();
  }

  /**
   * A exclusão das contas usa a sessão de cada contexto: nenhum teste fecha o navegador, que só cai
   * com o {@code playwright.close()} daqui, depois da limpeza.
   */
  @AfterEach
  void limparContasEContextos() {
    Throwable falha = null;
    for (ContaDeSmoke conta : contas) {
      try {
        conta.sairDoEncontroSeAtivo();
      } catch (Throwable erro) {
        if (falha == null) falha = erro;
      }
      try {
        conta.excluir();
      } catch (Throwable erro) {
        if (falha == null) falha = erro;
      }
    }
    for (BrowserContext ctx : contextos) {
      try {
        ctx.close();
      } catch (Throwable erro) {
        if (falha == null) falha = erro;
      }
    }
    contas.clear();
    contextos.clear();
    if (playwright != null) {
      playwright.close();
    }
    if (falha != null) {
      throw new AssertionError("Falha na limpeza das contas de smoke", falha);
    }
  }

  @Test
  void paginaInicialEInstalavel() {
    Browser browser = ambiente.abrirChromium(playwright);
    BrowserContext ctx = registrar(ambiente.novoContexto(browser, ServiceWorkerPolicy.ALLOW));
    Page page = ctx.newPage();
    Response resposta = page.navigate(ambiente.url(""));
    assertThat(resposta).isNotNull();
    assertThat(resposta.status()).isEqualTo(200);

    String hrefManifest = page.locator("link[rel=manifest]").getAttribute("href");
    assertThat(hrefManifest).isNotBlank();
    APIResponse manifestResp = ctx.request().get(ambiente.url(hrefManifest));
    try {
      assertThat(manifestResp.status()).isEqualTo(200);
      DocumentContext manifest = JsonPath.parse(manifestResp.text());
      assertThat(manifest.<String>read("$.name")).isEqualTo("Duora");
      assertThat(manifest.<String>read("$.display")).isEqualTo("standalone");
    } finally {
      manifestResp.dispose();
    }

    page.evaluate(ESPERAR_SERVICE_WORKER);
  }

  @Test
  void cabecalhosDeSeguranca() {
    comRequisicaoAnonima(req -> {
      APIResponse resposta = req.get(ambiente.url(""));
      try {
        assertThat(resposta.status()).isEqualTo(200);
        String csp = cabecalho(resposta, "content-security-policy");
        assertThat(csp)
            .isNotBlank()
            .contains("default-src 'self'")
            .doesNotContain("'unsafe-inline'")
            .doesNotContain("'unsafe-eval'");
        assertThat(cabecalho(resposta, "x-content-type-options")).isEqualTo("nosniff");
        assertThat(cabecalho(resposta, "referrer-policy")).isEqualTo("no-referrer");
        assertThat(cabecalho(resposta, "cross-origin-resource-policy")).isEqualTo("same-origin");
        assertThat(cabecalho(resposta, "permissions-policy")).isNotBlank();

        String hsts = cabecalho(resposta, "strict-transport-security");
        if (hsts != null) {
          Matcher matcher = MAX_AGE_HSTS.matcher(hsts);
          assertThat(matcher.find()).as("HSTS com max-age").isTrue();
          assertThat(Long.parseLong(matcher.group(1))).isGreaterThanOrEqualTo(31_536_000L);
        }
      } finally {
        resposta.dispose();
      }
    });
  }

  @Test
  void apiSemSessaoDa401() {
    comRequisicaoAnonima(req -> {
      for (String rota : List.of("api/perfil", "api/encontros/privados/cenarios")) {
        APIResponse resposta = req.get(ambiente.url(rota));
        try {
          assertThat(resposta.status()).as("GET /%s sem sessão", rota).isEqualTo(401);
        } finally {
          resposta.dispose();
        }
      }
    });
  }

  @Test
  void saudePublica() {
    comRequisicaoAnonima(req -> {
      APIResponse resposta = req.get(ambiente.url("api/saude"));
      try {
        assertThat(resposta.status()).isEqualTo(200);
        DocumentContext json = JsonPath.parse(resposta.text());
        assertThat(json.<Boolean>read("$.ok")).isTrue();
      } finally {
        resposta.dispose();
      }
    });
  }

  @Test
  void atuadorProtegido() {
    comRequisicaoAnonima(req -> {
      APIResponse env = req.get(ambiente.url("actuator/env"));
      try {
        assertThat(env.status()).isEqualTo(404);
      } finally {
        env.dispose();
      }

      APIResponse health = req.get(ambiente.url("actuator/health"));
      try {
        assertThat(health.status()).isIn(200, 404);
        if (health.status() == 200) {
          assertThat(health.text()).doesNotContain("\"details\"").doesNotContain("\"components\"");
        }
      } finally {
        health.dispose();
      }
    });
  }

  @Test
  void encontroPrivadoDeDuasContasDeTeste() {
    Browser browser = ambiente.abrirChromium(playwright);
    BrowserContext ctxA = registrar(ambiente.novoContexto(browser, ServiceWorkerPolicy.BLOCK));
    BrowserContext ctxB = registrar(ambiente.novoContexto(browser, ServiceWorkerPolicy.BLOCK));
    ContaDeSmoke contaA = registrar(ambiente.novaConta(ctxA));
    ContaDeSmoke contaB = registrar(ambiente.novaConta(ctxB));
    contaA.prepararPerfil("Smoke A");
    contaB.prepararPerfil("Smoke B");

    Page pageA = ctxA.newPage();
    Page pageB = ctxB.newPage();

    String linkConvite = criarConvitePelaUi(pageA);
    entrarPorConvitePelaUi(pageB, linkConvite);

    assertNoEncontroCom(pageA, "Smoke B");
    assertNoEncontroCom(pageB, "Smoke A");

    pageA
        .getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Sair").setExact(true))
        .click();
    pageA
        .getByRole(
            AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Sair agora").setExact(true))
        .click();

    assertNaDecisaoSobre(pageA, "Smoke B");
    assertNaDecisaoSobre(pageB, "Smoke A");
  }

  @Test
  void vozPassaPeloTurnPublico() throws Exception {
    Assumptions.assumeFalse(
        ambiente.semVoz(), "Teste de voz ignorado por -Dduora.smoke.semVoz=true");

    Path tempDir = Files.createTempDirectory("duora-smoke-audio-");
    Path wav = AmbienteDeSmoke.criarWavSenoidalTemporario(tempDir);
    Browser browser = ambiente.abrirChromiumComAudioSimulado(playwright, wav);
    try {
      BrowserContext ctxA = registrar(ambiente.novoContexto(browser, ServiceWorkerPolicy.BLOCK));
      BrowserContext ctxB = registrar(ambiente.novoContexto(browser, ServiceWorkerPolicy.BLOCK));
      ctxA.grantPermissions(List.of("microphone"));
      ctxB.grantPermissions(List.of("microphone"));
      ctxA.addInitScript(SONDA_VOZ_RELAY);
      ctxB.addInitScript(SONDA_VOZ_RELAY);

      ContaDeSmoke contaA = registrar(ambiente.novaConta(ctxA));
      ContaDeSmoke contaB = registrar(ambiente.novaConta(ctxB));
      contaA.prepararPerfil("Voz A");
      contaB.prepararPerfil("Voz B");

      Page pageA = ctxA.newPage();
      Page pageB = ctxB.newPage();

      List<String> cachesCredenciais = new CopyOnWriteArrayList<>();
      List<String> corposCredenciais = new CopyOnWriteArrayList<>();
      pageA.onResponse(resp -> {
        // Quando B entra, a negociação muda: o pedido de A com a anterior recebe 404 e é refeito.
        if (resp.url().endsWith("/credenciais") && resp.ok()) {
          cachesCredenciais.add(resp.headerValue("cache-control"));
          corposCredenciais.add(resp.text());
        }
      });

      String linkConvite = criarConvitePelaUi(pageA);
      entrarPorConvitePelaUi(pageB, linkConvite);
      assertNoEncontroCom(pageA, "Voz B");
      assertNoEncontroCom(pageB, "Voz A");

      pageA
          .getByRole(
              AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Entrar na voz").setExact(true))
          .click();
      pageB
          .getByRole(
              AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Entrar na voz").setExact(true))
          .click();

      Locator micA =
          pageA.getByRole(
              AriaRole.BUTTON,
              new Page.GetByRoleOptions().setName("Ligar microfone").setExact(true));
      Locator micB =
          pageB.getByRole(
              AriaRole.BUTTON,
              new Page.GetByRoleOptions().setName("Ligar microfone").setExact(true));
      assertThat(micA).isVisible();
      assertThat(micB).isVisible();

      aguardarTransporte(pageA);
      aguardarTransporte(pageB);

      micA.click();
      micB.click();

      assertThat(cachesCredenciais).isNotEmpty().allMatch("no-store"::equals);
      assertThat(corposCredenciais)
          .isNotEmpty()
          .allMatch(c -> c.contains("turn:") || c.contains("turns:"));

      AtomicReference<AmostraRelay> statsB = new AtomicReference<>();
      await()
          .atMost(Duration.ofSeconds(20))
          .pollInterval(Duration.ofMillis(500))
          .untilAsserted(() -> {
            AmostraRelay primeira = lerAmostraVoz(pageB);
            Thread.sleep(900);
            AmostraRelay segunda = lerAmostraVoz(pageB);
            assertThat(segunda.localType()).isEqualTo("relay");
            assertThat(segunda.remoteType()).isEqualTo("relay");
            assertThat(segunda.packetsReceived()).isGreaterThan(primeira.packetsReceived());
            assertThat(segunda.bytesReceived()).isGreaterThan(primeira.bytesReceived());
            assertThat(segunda.totalAudioEnergy()).isGreaterThan(primeira.totalAudioEnergy());
            statsB.set(segunda);
          });
      assertThat(statsB.get().selectedPairId()).isNotBlank();

      await()
          .atMost(Duration.ofSeconds(15))
          .pollInterval(Duration.ofMillis(500))
          .untilAsserted(() -> {
            AmostraRelay primeira = lerAmostraVoz(pageA);
            Thread.sleep(900);
            AmostraRelay segunda = lerAmostraVoz(pageA);
            assertThat(segunda.localType()).isEqualTo("relay");
            assertThat(segunda.remoteType()).isEqualTo("relay");
            assertThat(segunda.packetsReceived()).isGreaterThan(primeira.packetsReceived());
            assertThat(segunda.bytesReceived()).isGreaterThan(primeira.bytesReceived());
          });
    } finally {
      Files.deleteIfExists(wav);
      Files.deleteIfExists(tempDir);
    }
  }

  @Test
  void entrarRespondeSemEnviarParaPessoaReal() {
    String emailReservado = "smoke-" + UUID.randomUUID() + "@example.com";
    comRequisicaoAnonima(req -> {
      if (ambiente.ehLocalhost()) {
        APIResponse resposta =
            req.post(
                ambiente.url("api/conta/entrar"),
                RequestOptions.create()
                    .setHeader("X-Duora", "1")
                    .setData(
                        Map.of(
                            "email", emailReservado, "tokenVerificacao", "XXXX.DUMMY.TOKEN.XXXX")));
        try {
          assertThat(resposta.status()).isEqualTo(202);
        } finally {
          resposta.dispose();
        }
      } else {
        APIResponse resposta =
            req.post(
                ambiente.url("api/conta/entrar"),
                RequestOptions.create()
                    .setHeader("X-Duora", "1")
                    .setData(Map.of("email", emailReservado, "tokenVerificacao", "")));
        try {
          assertThat(resposta.status()).isEqualTo(422);
          assertThat(resposta.text()).contains("VERIFICACAO_HUMANA_FALHOU");
        } finally {
          resposta.dispose();
        }
      }
    });
  }

  private String criarConvitePelaUi(Page page) {
    page.navigate(ambiente.url("encontrar"));
    assertThat(
            page.getByRole(
                AriaRole.HEADING,
                new Page.GetByRoleOptions().setName("Encontrar alguém").setExact(true).setLevel(1)))
        .isVisible();
    page.getByRole(
            AriaRole.LINK, new Page.GetByRoleOptions().setName("Criar convite").setExact(true))
        .click();
    assertThat(
            page.getByRole(
                AriaRole.HEADING,
                new Page.GetByRoleOptions().setName("Criar convite").setExact(true).setLevel(1)))
        .isVisible();
    page.getByRole(
            AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Criar convite").setExact(true))
        .click();
    Locator campoLink = page.getByLabel("Link para a outra pessoa");
    assertThat(campoLink).hasValue(LINK_CONVITE);
    return campoLink.inputValue();
  }

  private void entrarPorConvitePelaUi(Page page, String linkConvite) {
    String destino = linkConvite.startsWith("http") ? linkConvite : ambiente.url(linkConvite);
    page.navigate(destino);
    assertThat(
            page.getByRole(
                AriaRole.HEADING,
                new Page.GetByRoleOptions()
                    .setName("Convite para um encontro")
                    .setExact(true)
                    .setLevel(1)))
        .isVisible();
    page.getByRole(
            AriaRole.BUTTON,
            new Page.GetByRoleOptions().setName("Entrar no encontro").setExact(true))
        .click();
  }

  /** Quem sai também vai para a decisão: "O encontro terminou." só aparece até o evento chegar. */
  private void assertNaDecisaoSobre(Page page, String apelidoDoPar) {
    assertThat(page).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(
            page.getByRole(
                AriaRole.HEADING,
                new Page.GetByRoleOptions()
                    .setName("Quer continuar a conversa com " + apelidoDoPar + "?")
                    .setExact(true)))
        .isVisible();
  }

  private void assertNoEncontroCom(Page page, String apelidoDoPar) {
    assertThat(page).hasURL(ambiente.url("encontro"));
    Locator parceiro =
        page.getByRole(AriaRole.LISTITEM)
            .filter(
                new Locator.FilterOptions()
                    .setHasText(
                        Pattern.compile(
                            "^" + RegexDoNavegador.literal(apelidoDoPar) + "( · sem sinal)?$")));
    assertThat(parceiro).isVisible();
  }

  private void aguardarTransporte(Page page) {
    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(300))
        .untilAsserted(() -> {
          AmostraRelay amostra = lerAmostraVoz(page);
          assertThat(amostra.localType()).isEqualTo("relay");
          assertThat(amostra.remoteType()).isEqualTo("relay");
        });
  }

  @SuppressWarnings("unchecked")
  private AmostraRelay lerAmostraVoz(Page page) {
    Map<String, Object> bruto =
        (Map<String, Object>) page.evaluate("() => window.__duoraSmokeVozAmostra()");
    return new AmostraRelay(
        (String) bruto.get("selectedPairId"),
        (String) bruto.get("localType"),
        (String) bruto.get("remoteType"),
        ((Number) bruto.get("packetsReceived")).longValue(),
        ((Number) bruto.get("bytesReceived")).longValue(),
        ((Number) bruto.get("totalAudioEnergy")).doubleValue());
  }

  private void comRequisicaoAnonima(Consumer<APIRequestContext> acao) {
    APIRequest.NewContextOptions opcoes = new APIRequest.NewContextOptions();
    if (ambiente.inseguro()) {
      opcoes.setIgnoreHTTPSErrors(true);
    }
    APIRequestContext req = playwright.request().newContext(opcoes);
    try {
      acao.accept(req);
    } finally {
      req.dispose();
    }
  }

  private static String cabecalho(APIResponse resposta, String nomeLower) {
    for (HttpHeader h : resposta.headersArray()) {
      if (h.name.toLowerCase(Locale.ROOT).equals(nomeLower)) {
        return h.value;
      }
    }
    return null;
  }

  private BrowserContext registrar(BrowserContext ctx) {
    contextos.add(ctx);
    return ctx;
  }

  private ContaDeSmoke registrar(ContaDeSmoke conta) {
    contas.add(conta);
    return conta;
  }

  private record AmostraRelay(
      String selectedPairId,
      String localType,
      String remoteType,
      long packetsReceived,
      long bytesReceived,
      double totalAudioEnergy) {}
}
