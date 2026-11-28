package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.AriaRole;
import java.time.LocalDate;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Varredura do axe-core ({@link Axe}) nas telas do encontro privado, um teste por estado: criar o
 * convite, entrar por ele e o painel do convite no terraço. Os cenários e as recusas vêm do
 * Playwright; o painel passa pelo servidor de verdade, da criação ao assento.
 */
class AxeConviteIT extends ContaE2eBase {

  private static final LocalDate NASCIMENTO_DE_ADULTO = LocalDate.of(1990, 5, 10);

  /** Fictício: a tela não confere o token, só o leva no POST. */
  private static final String CONVITE = "convite-ficticio-do-teste";

  private static final String DOIS_CENARIOS =
      """
      {"cenarios":[{"id":"terraco","nome":"Terraço"},{"id":"praia","nome":"Praia"}]}\
      """;

  private static final String CORPO_DO_LIMITE_DE_CONTA_NOVA =
      """
      {"type":"about:blank","title":"Limite de conta nova","status":429,\
      "codigo":"LIMITE_DE_CONTA_NOVA","mensagem":"Contas novas criam até 3 convites por dia."}\
      """;

  private static final String CORPO_DO_CONVITE_INVALIDO =
      """
      {"type":"about:blank","title":"Convite inválido","status":404,\
      "codigo":"CONVITE_INVALIDO","mensagem":"Este convite não vale mais."}\
      """;

  private static final String CORPO_DA_CAPACIDADE_CHEIA =
      """
      {"type":"about:blank","title":"Capacidade cheia","status":503,\
      "codigo":"CAPACIDADE_CHEIA",\
      "mensagem":"Todos os encontros estão ocupados. Tente de novo em 1 minuto."}\
      """;

  @Autowired private ContasDeTeste contas;

  @Test
  void criarConviteComDoisCenarios(Participantes participantes) {
    Page page = criarConvite(participantes);

    Locator grupo = page.getByRole(AriaRole.GROUP, new Page.GetByRoleOptions().setName("Cenário"));
    assertThat(grupo.getByRole(AriaRole.RADIO, new Locator.GetByRoleOptions().setName("Sortear")))
        .isChecked();
    assertThat(grupo.getByRole(AriaRole.RADIO)).hasCount(3);
    assertSemViolacoes(page, "criar convite: dois cenários");
  }

  @Test
  void criarConviteLimiteDeContaNova(Participantes participantes) {
    Page page = criarConvite(participantes);
    page.route(
        "**/api/encontros/privados",
        rota -> recusar(rota, 429, CORPO_DO_LIMITE_DE_CONTA_NOVA, Map.of()));

    page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Criar convite")).click();

    Locator alerta = page.getByRole(AriaRole.ALERT);
    assertThat(alerta).hasText("Contas novas criam até 3 convites por dia. Tente de novo amanhã.");
    assertThat(alerta).isFocused();
    assertSemViolacoes(page, "criar convite: limite de conta nova");
  }

  @Test
  void entrarPorConvite(Participantes participantes) {
    Page page = abrirConvite(participantes);

    assertThat(page.getByText("Alguém chamou você para um encontro privado no Duora.")).isVisible();
    assertThat(entrarNoEncontro(page)).isVisible();
    assertSemViolacoes(page, "entrar por convite");
  }

  @Test
  void entrarPorConviteAnonimo(Participantes participantes) {
    ContaPagina anonimo = ContaPagina.de(participantes.novo());
    anonimo.abrir(raiz() + "convite#convite=" + CONVITE);
    Page page = anonimo.page();

    assertThat(anonimo.heading("Convite para um encontro")).isVisible();
    assertThat(page.getByText("Para entrar no encontro, entre na sua conta.")).isVisible();
    assertThat(page.getByText("O convite fica guardado neste aparelho por 1 hora.")).isVisible();
    assertThat(page.locator("h1")).hasCount(1);
    assertSemViolacoes(page, "entrar por convite: anônimo");
  }

  @Test
  void conviteInvalido(Participantes participantes) {
    Page page = abrirConvite(participantes);
    page.route(
        "**/api/encontros/privados/entrar",
        rota -> recusar(rota, 404, CORPO_DO_CONVITE_INVALIDO, Map.of()));

    entrarNoEncontro(page).click();

    Locator alerta = page.getByRole(AriaRole.ALERT);
    assertThat(alerta).hasText("Este convite não vale mais. Peça um novo a quem chamou você.");
    assertThat(alerta).isFocused();
    assertSemViolacoes(page, "entrar por convite: convite inválido");
  }

  /** O botão fica indisponível até o Retry-After, no foco e na leitura. */
  @Test
  void capacidadeCheiaComEspera(Participantes participantes) {
    Page page = abrirConvite(participantes);
    page.route(
        "**/api/encontros/privados/entrar",
        rota -> recusar(rota, 503, CORPO_DA_CAPACIDADE_CHEIA, Map.of("Retry-After", "60")));

    entrarNoEncontro(page).click();

    assertThat(page.getByRole(AriaRole.ALERT))
        .hasText(
            "Todos os encontros estão ocupados. O convite continua valendo. Tente de novo em 1"
                + " minuto.");
    assertThat(entrarNoEncontro(page)).hasAttribute("aria-disabled", "true");
    assertSemViolacoes(page, "entrar por convite: capacidade cheia");
  }

  /**
   * Do começo ao fim no servidor: criar o convite pede o assento e abre o terraço, que mostra o
   * link do encontro privado para copiar.
   */
  @Test
  void painelDoConvitePrivado(Participantes participantes) {
    ContaPagina conta = comConta(participantes);
    Page page = conta.page();
    conta.abrir(raiz() + "encontrar/convite");
    assertThat(conta.heading("Encontro privado")).isVisible();

    page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Criar convite")).click();

    assertThat(page.getByLabel("Link para a outra pessoa"))
        .hasValue(Pattern.compile("/convite#convite=.+"));
    assertSemViolacoes(page, "painel do convite privado");
  }

  /** Abre Criar convite com dois cenários respondidos pelo Playwright. */
  private Page criarConvite(Participantes participantes) {
    ContaPagina conta = comConta(participantes);
    Page page = conta.page();
    page.route(
        "**/api/encontros/privados/cenarios",
        rota ->
            rota.fulfill(
                new Route.FulfillOptions()
                    .setStatus(200)
                    .setContentType("application/json")
                    .setBody(DOIS_CENARIOS)));
    conta.abrir(raiz() + "encontrar/convite");
    assertThat(conta.heading("Encontro privado")).isVisible();
    assertThat(page.locator("h1")).hasCount(1);
    return page;
  }

  /** Abre o link do convite com uma conta ativa: a página não gasta o convite. */
  private Page abrirConvite(Participantes participantes) {
    ContaPagina conta = comConta(participantes);
    conta.abrir(raiz() + "convite#convite=" + CONVITE);
    assertThat(conta.heading("Convite para um encontro")).isVisible();
    assertThat(conta.page().locator("h1")).hasCount(1);
    return conta.page();
  }

  private ContaPagina comConta(Participantes participantes) {
    return ContaPagina.de(
        Contas.comConta(participantes.novo(), contas.criar("Lua", NASCIMENTO_DE_ADULTO), raiz()));
  }

  private static void recusar(
      Route rota, int status, String corpo, Map<String, String> cabecalhos) {
    rota.fulfill(
        new Route.FulfillOptions()
            .setStatus(status)
            .setContentType("application/problem+json")
            .setHeaders(cabecalhos)
            .setBody(corpo));
  }

  private static Locator entrarNoEncontro(Page page) {
    return page.getByRole(
        AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Entrar no encontro"));
  }
}
