package bipotheking.net.duora.e2e.piloto;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.microsoft.playwright.APIRequest;
import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ReducedMotion;
import com.microsoft.playwright.options.RequestOptions;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Fábrica e ambiente da rodada de agentes contra {@code -Dduora.url}: cria até 24 contas {@code
 * @teste.duora.invalid} variadas (amizade, namoro compatível/incompatível, faixas etárias, raio São
 * Paulo/Campinas) via {@code POST /api/teste/sessao} e {@code PUT /api/perfil*}, com limpeza
 * obrigatória por {@code POST /api/conta/exclusao}.
 */
final class PerfisDaRodada {

  private static final int LARGURA = 1440;
  private static final int ALTURA = 900;
  private static final double SP_LAT_CENTRO = -23.5505;
  private static final double SP_LON_CENTRO = -46.6333;
  private static final double SP_LAT_PAULISTA = -23.5614;
  private static final double SP_LON_PAULISTA = -46.6559;
  private static final double CAMPINAS_LAT = -22.9056;
  private static final double CAMPINAS_LON = -47.0608;
  private static final double CAMPINAS_LAT_2 = -22.9120;
  private static final double CAMPINAS_LON_2 = -47.0700;

  private final URI baseUri;
  private final String urlBase;
  private final String segredoTeste;
  private final boolean inseguro;
  private final boolean semVoz;
  private final String cookieDoAdmin;

  private PerfisDaRodada(
      URI baseUri,
      String urlBase,
      String segredoTeste,
      boolean inseguro,
      boolean semVoz,
      String cookieDoAdmin) {
    this.baseUri = baseUri;
    this.urlBase = urlBase;
    this.segredoTeste = segredoTeste;
    this.inseguro = inseguro;
    this.semVoz = semVoz;
    this.cookieDoAdmin = cookieDoAdmin;
  }

  static PerfisDaRodada carregar() {
    String urlBruta = System.getProperty("duora.url", "").strip();
    if (urlBruta.isEmpty()) {
      throw new IllegalStateException(
          "Propriedade obrigatória ausente: -Dduora.url=https://meetduora.com");
    }
    String normalizada = urlBruta.endsWith("/") ? urlBruta : urlBruta + "/";
    URI uri = URI.create(normalizada);
    String host = uri.getHost();
    if (host == null || host.isBlank()) {
      throw new IllegalStateException("duora.url inválida: " + urlBruta);
    }
    boolean ehLocal = ehHostLocal(host);
    boolean inseguroPedido =
        Boolean.parseBoolean(System.getProperty("duora.smoke.inseguro", "false"));
    if (inseguroPedido && !ehLocal) {
      throw new IllegalStateException(
          "duora.smoke.inseguro=true só é permitido contra localhost/127.0.0.1");
    }
    String segredo = System.getProperty("duora.teste.segredo", "").strip();
    boolean semVoz = Boolean.parseBoolean(System.getProperty("duora.smoke.semVoz", "false"));
    String cookieDoAdmin = System.getProperty("duora.piloto.admin.cookie", "").strip();
    if (!cookieDoAdmin.isEmpty() && !ehLocal) {
      throw new IllegalStateException(
          "duora.piloto.admin.cookie só é permitido contra localhost/127.0.0.1");
    }
    return new PerfisDaRodada(
        uri, normalizada, segredo, inseguroPedido && ehLocal, semVoz, cookieDoAdmin);
  }

  private static boolean ehHostLocal(String host) {
    String h = host.toLowerCase(Locale.ROOT);
    return "localhost".equals(h) || "127.0.0.1".equals(h) || "::1".equals(h) || "[::1]".equals(h);
  }

  String url(String caminhoRelativo) {
    String limpo = caminhoRelativo.startsWith("/") ? caminhoRelativo.substring(1) : caminhoRelativo;
    return urlBase + limpo;
  }

  String alvoSemPii() {
    int porta = baseUri.getPort();
    return baseUri.getScheme() + "://" + baseUri.getHost() + (porta > 0 ? ":" + porta : "");
  }

  boolean ehLocalhost() {
    String host = baseUri.getHost();
    return host != null && ehHostLocal(host);
  }

  boolean semVoz() {
    return semVoz;
  }

  /** Só em localhost: a rodada muda a capacidade do piloto e lê as métricas. */
  boolean temAdmin() {
    return !cookieDoAdmin.isEmpty();
  }

  String segredoTeste() {
    if (segredoTeste.isEmpty()) {
      throw new IllegalStateException(
          "Propriedade obrigatória ausente para contas de teste: -Dduora.teste.segredo=...");
    }
    return segredoTeste;
  }

  Browser abrirChromium(Playwright playwright) {
    return playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
  }

  BrowserContext novoContexto(Browser browser) {
    Browser.NewContextOptions opcoes =
        new Browser.NewContextOptions()
            .setViewportSize(LARGURA, ALTURA)
            .setReducedMotion(ReducedMotion.REDUCE)
            .setServiceWorkers(ServiceWorkerPolicy.BLOCK);
    if (inseguro) {
      opcoes.setIgnoreHTTPSErrors(true);
    }
    return browser.newContext(opcoes);
  }

  APIRequestContext novoRequestContext(Playwright playwright) {
    APIRequest.NewContextOptions opcoes = new APIRequest.NewContextOptions();
    if (inseguro) {
      opcoes.setIgnoreHTTPSErrors(true);
    }
    return playwright.request().newContext(opcoes);
  }

  record EspecificacaoDePerfil(
      String grupo,
      String apelido,
      String nascimento,
      List<String> intencoes,
      int idadeMinima,
      int idadeMaxima,
      String raio,
      boolean raioObrigatorio,
      @Nullable Double latitude,
      @Nullable Double longitude,
      @Nullable String genero,
      List<String> interesses) {}

  static List<EspecificacaoDePerfil> especificacoesLote24() {
    List<EspecificacaoDePerfil> lista = new ArrayList<>(24);

    // 1. Amizade compatível SP (4 contas -> 2 pares; idades 28..29, faixa 25..31)
    for (int i = 1; i <= 4; i++) {
      boolean centro = i % 2 == 1;
      lista.add(
          new EspecificacaoDePerfil(
              "AMIZADE_SP",
              "Amizade " + i,
              "1998-05-1" + i,
              List.of("AMIZADE"),
              25,
              31,
              "ATE_20_KM",
              true,
              centro ? SP_LAT_CENTRO : SP_LAT_PAULISTA,
              centro ? SP_LON_CENTRO : SP_LON_PAULISTA,
              null,
              List.of()));
    }

    // 2. Namoro compatível SP (4 contas -> 2 pares: 2 MULHER->HOMEM, 2 HOMEM->MULHER; faixa 32..36)
    for (int i = 1; i <= 2; i++) {
      lista.add(
          new EspecificacaoDePerfil(
              "NAMORO_COMPATIVEL",
              "Namoro M" + i,
              "1993-04-1" + i,
              List.of("NAMORO"),
              32,
              36,
              "ATE_20_KM",
              true,
              SP_LAT_CENTRO,
              SP_LON_CENTRO,
              "MULHER",
              List.of("HOMEM")));
      lista.add(
          new EspecificacaoDePerfil(
              "NAMORO_COMPATIVEL",
              "Namoro H" + i,
              "1992-04-1" + i,
              List.of("NAMORO"),
              32,
              36,
              "ATE_20_KM",
              true,
              SP_LAT_PAULISTA,
              SP_LON_PAULISTA,
              "HOMEM",
              List.of("MULHER")));
    }

    // 3. Faixa etária compatível (2 contas -> 1 par; idades 54 e 56, faixa 52..58)
    lista.add(amizadeSemLimite("FAIXA_COMPATIVEL", "Faixa 54", "1972-03-10", 52, 58));
    lista.add(amizadeSemLimite("FAIXA_COMPATIVEL", "Faixa 56", "1970-03-10", 52, 58));

    // 4. Raio curto São Paulo compatível (2 contas -> 1 par; ~2,6 km < 5 km; faixa 37..42)
    lista.add(
        new EspecificacaoDePerfil(
            "RAIO_SP_COMPATIVEL",
            "Raio SP 1",
            "1987-06-15",
            List.of("AMIZADE"),
            37,
            42,
            "ATE_5_KM",
            true,
            SP_LAT_CENTRO,
            SP_LON_CENTRO,
            null,
            List.of()));
    lista.add(
        new EspecificacaoDePerfil(
            "RAIO_SP_COMPATIVEL",
            "Raio SP 2",
            "1986-06-15",
            List.of("AMIZADE"),
            37,
            42,
            "ATE_5_KM",
            true,
            SP_LAT_PAULISTA,
            SP_LON_PAULISTA,
            null,
            List.of()));

    // 5. Campinas compatível (2 contas -> 1 par; AMIZADE+NAMORO; faixa 43..47)
    lista.add(
        new EspecificacaoDePerfil(
            "CAMPINAS_COMPATIVEL",
            "Campinas 1",
            "1982-08-20",
            List.of("AMIZADE", "NAMORO"),
            43,
            47,
            "ATE_20_KM",
            true,
            CAMPINAS_LAT,
            CAMPINAS_LON,
            "PESSOA_NAO_BINARIA",
            List.of("PESSOA_NAO_BINARIA")));
    lista.add(
        new EspecificacaoDePerfil(
            "CAMPINAS_COMPATIVEL",
            "Campinas 2",
            "1981-08-20",
            List.of("AMIZADE", "NAMORO"),
            43,
            47,
            "ATE_20_KM",
            true,
            CAMPINAS_LAT_2,
            CAMPINAS_LON_2,
            "PESSOA_NAO_BINARIA",
            List.of("PESSOA_NAO_BINARIA")));

    // 6. 10 contas mutuamente incompatíveis (namoro gênero/interesse, faixa etária, raio SP vs
    // Campinas)
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Namoro HH",
            "2004-02-01",
            List.of("NAMORO"),
            18,
            24,
            "ATE_5_KM",
            true,
            SP_LAT_CENTRO,
            SP_LON_CENTRO,
            "HOMEM",
            List.of("HOMEM")));
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Namoro MM",
            "2004-02-02",
            List.of("NAMORO"),
            18,
            24,
            "ATE_5_KM",
            true,
            SP_LAT_CENTRO,
            SP_LON_CENTRO,
            "MULHER",
            List.of("MULHER")));
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Namoro Outro",
            "2004-02-03",
            List.of("NAMORO"),
            18,
            24,
            "ATE_5_KM",
            true,
            SP_LAT_CENTRO,
            SP_LON_CENTRO,
            "OUTRO",
            List.of("PESSOA_NAO_BINARIA")));
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Namoro PNB",
            "2004-02-04",
            List.of("NAMORO"),
            18,
            24,
            "ATE_5_KM",
            true,
            SP_LAT_CENTRO,
            SP_LON_CENTRO,
            "PESSOA_NAO_BINARIA",
            List.of("MULHER")));
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Faixa Jovem",
            "2006-05-01",
            List.of("AMIZADE"),
            65,
            75,
            "ATE_5_KM",
            true,
            SP_LAT_CENTRO,
            SP_LON_CENTRO,
            null,
            List.of()));
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Faixa Senior",
            "1956-05-01",
            List.of("AMIZADE"),
            60,
            64,
            "ATE_5_KM",
            true,
            SP_LAT_CENTRO,
            SP_LON_CENTRO,
            null,
            List.of()));
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Faixa Media",
            "1964-05-01",
            List.of("AMIZADE"),
            78,
            85,
            "ATE_5_KM",
            true,
            SP_LAT_CENTRO,
            SP_LON_CENTRO,
            null,
            List.of()));
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Raio SP",
            "1977-07-01",
            List.of("AMIZADE"),
            48,
            51,
            "ATE_20_KM",
            true,
            SP_LAT_CENTRO,
            SP_LON_CENTRO,
            null,
            List.of()));
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Raio Campinas",
            "1976-07-01",
            List.of("AMIZADE"),
            48,
            51,
            "ATE_20_KM",
            true,
            CAMPINAS_LAT,
            CAMPINAS_LON,
            null,
            List.of()));
    lista.add(
        new EspecificacaoDePerfil(
            "INCOMPATIVEIS",
            "Inc Campinas 67",
            "1959-07-01",
            List.of("AMIZADE"),
            65,
            69,
            "ATE_5_KM",
            true,
            CAMPINAS_LAT,
            CAMPINAS_LON,
            null,
            List.of()));

    return List.copyOf(lista);
  }

  static EspecificacaoDePerfil amizadeSemLimite(
      String grupo, String apelido, String nascimento, int idadeMinima, int idadeMaxima) {
    return new EspecificacaoDePerfil(
        grupo,
        apelido,
        nascimento,
        List.of("AMIZADE"),
        idadeMinima,
        idadeMaxima,
        "SEM_LIMITE",
        false,
        null,
        null,
        null,
        List.of());
  }

  List<Agente> criarLote24(Playwright playwright, List<Agente> rastreados) {
    List<EspecificacaoDePerfil> specs = especificacoesLote24();
    List<Agente> criados = new ArrayList<>(specs.size());
    for (EspecificacaoDePerfil spec : specs) {
      criados.add(criarAgente(playwright, rastreados, spec));
    }
    return criados;
  }

  Agente criarAgente(Playwright playwright, List<Agente> rastreados, EspecificacaoDePerfil spec) {
    APIRequestContext req = novoRequestContext(playwright);
    String contaId;
    try {
      String email = "piloto-" + UUID.randomUUID() + "@teste.duora.invalid";
      contaId = abrirSessao(req, email, spec.nascimento());
    } catch (RuntimeException | Error falha) {
      req.dispose();
      throw falha;
    }
    // Rastreado antes do perfil: se ele falhar, a limpeza ainda exclui a conta já criada.
    Agente agente = new Agente(this, req, null, contaId, spec.apelido(), spec.grupo());
    rastreados.add(agente);
    configurarPerfil(req, spec);
    return agente;
  }

  Agente criarAgenteNoBrowser(
      Browser browser, List<Agente> rastreados, EspecificacaoDePerfil spec) {
    BrowserContext ctx = novoContexto(browser);
    String contaId;
    try {
      String email = "piloto-" + UUID.randomUUID() + "@teste.duora.invalid";
      contaId = abrirSessao(ctx.request(), email, spec.nascimento());
    } catch (RuntimeException | Error falha) {
      ctx.close();
      throw falha;
    }
    // Rastreado antes do perfil: se ele falhar, a limpeza ainda exclui a conta já criada.
    Agente agente = new Agente(this, ctx.request(), ctx, contaId, spec.apelido(), spec.grupo());
    rastreados.add(agente);
    configurarPerfil(ctx.request(), spec);
    return agente;
  }

  /**
   * A sessão de um admin que já existe no servidor ({@code duora_sessao=...}): a entrada de teste
   * não serve, porque o servidor nunca aceita {@code @teste.duora.invalid} como admin. Fica fora da
   * limpeza, que exclui as contas; o contexto cai com o {@code playwright.close()}.
   */
  APIRequestContext requisicoesDoAdmin(Playwright playwright) {
    if (!temAdmin()) {
      throw new IllegalStateException("Rodada sem -Dduora.piloto.admin.cookie=duora_sessao=...");
    }
    return playwright
        .request()
        .newContext(
            new APIRequest.NewContextOptions()
                .setExtraHTTPHeaders(Map.of("Cookie", cookieDoAdmin)));
  }

  private String abrirSessao(APIRequestContext req, String email, String nascimento) {
    for (int tentativa = 1; tentativa <= 4; tentativa++) {
      APIResponse resposta =
          req.post(
              url("api/teste/sessao"),
              RequestOptions.create()
                  .setHeader("X-Duora", "1")
                  .setHeader("Authorization", "Bearer " + segredoTeste())
                  .setData(Map.of("email", email, "nascimento", nascimento)));
      try {
        if (resposta.status() == 200) {
          DocumentContext json = JsonPath.parse(resposta.text());
          return json.read("$.contaId");
        }
        if (resposta.status() == 429 && tentativa < 4) {
          esperarRetryAfter(resposta);
          continue;
        }
        throw new IllegalStateException(
            "Falha ao abrir sessão de teste em /api/teste/sessao: HTTP "
                + resposta.status()
                + " - "
                + resposta.text());
      } finally {
        resposta.dispose();
      }
    }
    throw new IllegalStateException("Excedeu tentativas em /api/teste/sessao");
  }

  private void configurarPerfil(APIRequestContext req, EspecificacaoDePerfil spec) {
    Map<String, Object> perfil = new HashMap<>();
    perfil.put("versao", null);
    perfil.put("apelido", spec.apelido());
    perfil.put("pronomes", null);
    perfil.put("descricaoPronomes", null);
    perfil.put("intencoes", spec.intencoes());
    perfil.put("bio", "Agente da rodada do piloto");
    putJson(req, "api/perfil", perfil, 200);

    if (spec.latitude() != null && spec.longitude() != null) {
      putJson(
          req,
          "api/perfil/localizacao",
          Map.of("latitude", spec.latitude(), "longitude", spec.longitude()),
          204);
    }

    Map<String, Object> preferencias = new HashMap<>();
    preferencias.put("versao", null);
    preferencias.put("idadeMinima", spec.idadeMinima());
    preferencias.put("idadeMaxima", spec.idadeMaxima());
    preferencias.put("raio", spec.raio());
    preferencias.put("raioObrigatorio", spec.raioObrigatorio());
    putJson(req, "api/perfil/preferencias", preferencias, 200);

    if (spec.intencoes().contains("NAMORO")) {
      Map<String, Object> namoro = new HashMap<>();
      namoro.put("genero", Objects.requireNonNull(spec.genero()));
      namoro.put("descricaoGenero", "OUTRO".equals(spec.genero()) ? "Agente da rodada" : null);
      namoro.put("interesses", spec.interesses());
      namoro.put("consentimento", true);
      putJson(req, "api/perfil/namoro", namoro, 200);
    }
  }

  private void putJson(
      APIRequestContext req, String caminho, Map<String, Object> corpo, int statusEsperado) {
    APIResponse resposta =
        req.put(url(caminho), RequestOptions.create().setHeader("X-Duora", "1").setData(corpo));
    try {
      if (resposta.status() != statusEsperado) {
        throw new IllegalStateException(
            "Falha em PUT /" + caminho + ": HTTP " + resposta.status() + " - " + resposta.text());
      }
    } finally {
      resposta.dispose();
    }
  }

  private static void esperarRetryAfter(APIResponse resposta) {
    long segundos = 5L;
    String retry = resposta.headers().get("retry-after");
    if (retry != null) {
      try {
        segundos = Math.max(1L, Math.min(65L, Long.parseLong(retry.strip())));
      } catch (NumberFormatException ignored) {
      }
    }
    try {
      Thread.sleep(segundos * 1_000L);
    } catch (InterruptedException interrupcao) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Espera de limite de taxa interrompida", interrupcao);
    }
  }

  static final class Agente {

    private final PerfisDaRodada ambiente;
    private final APIRequestContext request;
    private final @Nullable BrowserContext browserContext;
    private final String contaId;
    private final String apelido;
    private final String grupo;
    private boolean excluida;

    Agente(
        PerfisDaRodada ambiente,
        APIRequestContext request,
        @Nullable BrowserContext browserContext,
        String contaId,
        String apelido,
        String grupo) {
      this.ambiente = ambiente;
      this.request = request;
      this.browserContext = browserContext;
      this.contaId = contaId;
      this.apelido = apelido;
      this.grupo = grupo;
    }

    String contaId() {
      return contaId;
    }

    String apelido() {
      return apelido;
    }

    String grupo() {
      return grupo;
    }

    APIRequestContext request() {
      return request;
    }

    BrowserContext browserContext() {
      return Objects.requireNonNull(browserContext, "browserContext");
    }

    EstadoFilaJson entrarNaFila() {
      APIResponse resp =
          request.post(
              ambiente.url("api/fila"),
              RequestOptions.create().setHeader("X-Duora", "1").setData(Map.of()));
      try {
        if (resp.status() != 200) {
          throw new IllegalStateException(
              "Falha em POST /api/fila ("
                  + apelido
                  + "): HTTP "
                  + resp.status()
                  + " - "
                  + resp.text());
        }
        return EstadoFilaJson.ler(resp.text());
      } finally {
        resp.dispose();
      }
    }

    @Nullable EstadoFilaJson estadoNaFila() {
      APIResponse resp = request.get(ambiente.url("api/fila"));
      try {
        if (resp.status() == 404) {
          return null;
        }
        if (resp.status() != 200) {
          throw new IllegalStateException(
              "Falha em GET /api/fila ("
                  + apelido
                  + "): HTTP "
                  + resp.status()
                  + " - "
                  + resp.text());
        }
        return EstadoFilaJson.ler(resp.text());
      } finally {
        resp.dispose();
      }
    }

    void desistirDaFila() {
      if (excluida) {
        return;
      }
      APIResponse resp =
          request.delete(
              ambiente.url("api/fila"), RequestOptions.create().setHeader("X-Duora", "1"));
      resp.dispose();
    }

    int consultarEncontroStatus() {
      APIResponse resp = request.get(ambiente.url("api/encontro"));
      try {
        return resp.status();
      } finally {
        resp.dispose();
      }
    }

    void pedirEncerramento(String chave) {
      APIResponse resp =
          request.post(
              ambiente.url("api/encontro/encerrar"),
              RequestOptions.create()
                  .setHeader("X-Duora", "1")
                  .setHeader("Idempotency-Key", chave));
      try {
        if (resp.status() != 200) {
          throw new IllegalStateException(
              "Falha em POST /api/encontro/encerrar: HTTP " + resp.status() + " - " + resp.text());
        }
      } finally {
        resp.dispose();
      }
    }

    void responderEncerramento(boolean aceito) {
      APIResponse resp =
          request.post(
              ambiente.url("api/encontro/encerrar/resposta"),
              RequestOptions.create().setHeader("X-Duora", "1").setData(Map.of("aceito", aceito)));
      try {
        if (resp.status() != 204 && resp.status() != 200) {
          throw new IllegalStateException(
              "Falha em POST /api/encontro/encerrar/resposta: HTTP "
                  + resp.status()
                  + " - "
                  + resp.text());
        }
      } finally {
        resp.dispose();
      }
    }

    void sairDoEncontroSeAtivo() {
      if (excluida) {
        return;
      }
      APIResponse resp =
          request.post(
              ambiente.url("api/encontro/sair"), RequestOptions.create().setHeader("X-Duora", "1"));
      resp.dispose();
    }

    void bloquearEncontro(String encontroId) {
      APIResponse resp =
          request.post(
              ambiente.url("api/bloqueios"),
              RequestOptions.create()
                  .setHeader("X-Duora", "1")
                  .setData(Map.of("contexto", Map.of("tipo", "ENCONTRO", "id", encontroId))));
      try {
        if (resp.status() != 204) {
          throw new IllegalStateException(
              "Falha em POST /api/bloqueios: HTTP " + resp.status() + " - " + resp.text());
        }
      } finally {
        resp.dispose();
      }
    }

    int consultarDecisaoStatus(String encontroId) {
      APIResponse resp = request.get(ambiente.url("api/encontros/" + encontroId + "/decisao"));
      try {
        return resp.status();
      } finally {
        resp.dispose();
      }
    }

    void votarDecisao(String encontroId, String resposta) {
      APIResponse resp =
          request.post(
              ambiente.url("api/encontros/" + encontroId + "/decisao"),
              RequestOptions.create()
                  .setHeader("X-Duora", "1")
                  .setHeader("Idempotency-Key", UUID.randomUUID().toString())
                  .setData(Map.of("resposta", resposta)));
      try {
        if (resp.status() != 200) {
          throw new IllegalStateException(
              "Falha em POST /api/encontros/" + encontroId + "/decisao: HTTP " + resp.status());
        }
      } finally {
        resp.dispose();
      }
    }

    void enviarFeedback(String encontroId, String resposta, @Nullable String comentario) {
      Map<String, Object> corpo = new HashMap<>();
      corpo.put("resposta", resposta);
      if (comentario != null) {
        corpo.put("comentario", comentario);
      }
      APIResponse resp =
          request.post(
              ambiente.url("api/encontros/" + encontroId + "/feedback"),
              RequestOptions.create()
                  .setHeader("X-Duora", "1")
                  .setHeader("Idempotency-Key", UUID.randomUUID().toString())
                  .setData(corpo));
      try {
        if (resp.status() != 201) {
          throw new IllegalStateException(
              "Falha em POST /api/encontros/" + encontroId + "/feedback: HTTP " + resp.status());
        }
      } finally {
        resp.dispose();
      }
    }

    String primeiraConexaoId() {
      APIResponse resp = request.get(ambiente.url("api/conexoes"));
      try {
        if (resp.status() != 200) {
          throw new IllegalStateException("Falha em GET /api/conexoes: HTTP " + resp.status());
        }
        DocumentContext json = JsonPath.parse(resp.text());
        List<String> ids = json.read("$[*].id");
        if (ids.isEmpty()) {
          throw new IllegalStateException("Nenhuma conexão ativa encontrada");
        }
        return ids.getFirst();
      } finally {
        resp.dispose();
      }
    }

    void enviarMensagemConexao(String conexaoId, String texto) {
      APIResponse resp =
          request.post(
              ambiente.url("api/conexoes/" + conexaoId + "/mensagens"),
              RequestOptions.create()
                  .setHeader("X-Duora", "1")
                  .setHeader("Idempotency-Key", UUID.randomUUID().toString())
                  .setData(Map.of("texto", texto)));
      try {
        if (resp.status() != 201) {
          throw new IllegalStateException(
              "Falha em POST /api/conexoes/" + conexaoId + "/mensagens: HTTP " + resp.status());
        }
      } finally {
        resp.dispose();
      }
    }

    void excluir() {
      if (excluida) {
        return;
      }
      try {
        APIResponse resp =
            request.post(
                ambiente.url("api/conta/exclusao"),
                RequestOptions.create()
                    .setHeader("X-Duora", "1")
                    .setData(Map.of("confirmo", true)));
        try {
          if (resp.status() != 204 && resp.status() != 401) {
            throw new IllegalStateException(
                "Falha ao excluir conta de teste: HTTP " + resp.status() + " - " + resp.text());
          }
          excluida = true;
        } finally {
          resp.dispose();
        }
      } finally {
        if (browserContext != null) {
          browserContext.close();
        } else {
          request.dispose();
        }
      }
    }
  }

  record EstadoFilaJson(String situacao, @Nullable Integer posicao, @Nullable String encontroId) {

    static EstadoFilaJson ler(String corpo) {
      DocumentContext json = JsonPath.parse(corpo);
      return new EstadoFilaJson(
          json.read("$.situacao"), json.read("$.posicao"), json.read("$.encontroId"));
    }
  }
}
