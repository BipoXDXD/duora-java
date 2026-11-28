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
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Varredura do axe-core ({@link Axe}) em cada estado de Encontrar alguém, um teste por estado. O
 * perfil, a fila, o movimento e a localização vêm do Playwright: a tela não depende da fila de
 * verdade. Cada estado confere também que a casca deixa um só {@code h1}.
 */
class AxeEncontrarIT extends ContaE2eBase {

  private static final LocalDate NASCIMENTO_DE_ADULTO = LocalDate.of(1990, 5, 10);

  private static final String PERFIL_PRONTO =
      """
      {"versao":2,"apelido":"Lua","pronomes":null,"descricaoPronomes":null,\
      "intencoes":["AMIZADE"],"bio":"","pausada":false,"prontoParaFila":true,"pendencias":[],\
      "foto":{"aprovada":null,"pendente":null,"recusadaEm":null}}\
      """;

  private static final String PERFIL_PAUSADO =
      """
      {"versao":2,"apelido":"Lua","pronomes":null,"descricaoPronomes":null,\
      "intencoes":["AMIZADE"],"bio":"","pausada":true,"prontoParaFila":false,"pendencias":[],\
      "foto":{"aprovada":null,"pendente":null,"recusadaEm":null}}\
      """;

  private static final String PERFIL_SEM_DADOS_DE_NAMORO =
      """
      {"versao":2,"apelido":"Lua","pronomes":null,"descricaoPronomes":null,\
      "intencoes":["AMIZADE","NAMORO"],"bio":"","pausada":false,"prontoParaFila":false,\
      "pendencias":["DADOS_DE_NAMORO"],\
      "foto":{"aprovada":null,"pendente":null,"recusadaEm":null}}\
      """;

  private static final String NA_FILA =
      """
      {"situacao":"AGUARDANDO_COMPATIVEL","desde":"2026-11-28T12:00:00Z","posicao":null,\
      "estimativaMinutos":null,"encontroId":null,"cenario":null}\
      """;

  private static final String FORA_DA_FILA =
      """
      {"type":"about:blank","title":"Fora da fila","status":404,"codigo":"FORA_DA_FILA",\
      "mensagem":"Você não está na fila."}\
      """;

  private static final String COM_HORARIOS =
      "{\"esperaTipicaMinutos\":3,\"horasDePico\":[19,20,21]}";
  private static final String SEM_MOVIMENTO = "{\"esperaTipicaMinutos\":null,\"horasDePico\":[]}";

  private static final String CORPO_DO_LIMITE =
      """
      {"type":"about:blank","title":"Limite de taxa","status":429,"codigo":"LIMITE_DE_TAXA",\
      "mensagem":"Muitas tentativas."}\
      """;

  @Autowired private ContasDeTeste contas;

  @Test
  void encontrarComHorarios(Participantes participantes) {
    Page page = encontrar(participantes, PERFIL_PRONTO, null, COM_HORARIOS);

    assertThat(page.getByText("Horários com mais gente: 19h, 20h e 21h.")).isVisible();
    assertThat(entrarNaFila(page)).not().hasAttribute("aria-disabled", "true");
    assertSemViolacoes(page, "encontrar: com horários");
  }

  @Test
  void encontrarPausada(Participantes participantes) {
    Page page = encontrar(participantes, PERFIL_PAUSADO, null, SEM_MOVIMENTO);

    assertThat(entrarNaFila(page)).hasAttribute("aria-disabled", "true");
    assertThat(entrarNaFila(page))
        .hasAccessibleDescription(
            "Sua conta está pausada. Volte a aparecer em Meu perfil para entrar na fila. Meu perfil");
    assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Criar convite")))
        .isVisible();
    assertSemViolacoes(page, "encontrar: conta pausada");
  }

  @Test
  void encontrarComPendenciaDeNamoro(Participantes participantes) {
    Page page = encontrar(participantes, PERFIL_SEM_DADOS_DE_NAMORO, null, SEM_MOVIMENTO);

    assertThat(page.getByText("Preencha os dados de namoro para entrar na fila.")).isVisible();
    assertThat(
            page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Dados de namoro")))
        .hasAttribute("href", "/perfil/namoro");
    assertSemViolacoes(page, "encontrar: pendência de namoro");
  }

  @Test
  void encontrarJaNaFila(Participantes participantes) {
    Page page = encontrar(participantes, PERFIL_PRONTO, NA_FILA, SEM_MOVIMENTO);

    assertThat(page.getByText("Você já está na fila.")).isVisible();
    assertThat(
            page.getByRole(
                AriaRole.LINK, new Page.GetByRoleOptions().setName("Voltar para a fila")))
        .isVisible();
    assertSemViolacoes(page, "encontrar: já na fila");
  }

  /** O 429 sem Retry-After vira a espera padrão de 1 minuto, num alerta que recebe o foco. */
  @Test
  void encontrarComErroDeLimite(Participantes participantes) {
    Page page = encontrar(participantes, PERFIL_PRONTO, null, SEM_MOVIMENTO);
    page.route(
        "**/api/fila",
        rota -> {
          if ("POST".equals(rota.request().method())) {
            rota.fulfill(
                new Route.FulfillOptions()
                    .setStatus(429)
                    .setContentType("application/problem+json")
                    .setBody(CORPO_DO_LIMITE));
          } else {
            rota.fallback();
          }
        });

    entrarNaFila(page).click();

    Locator alerta = page.getByRole(AriaRole.ALERT);
    assertThat(alerta).hasText("Muitas tentativas. Tente de novo em 1 minuto.");
    assertThat(alerta).isFocused();
    assertSemViolacoes(page, "encontrar: erro de limite");
  }

  /**
   * Entrar na fila é navegação interna: o botão some com a tela e o foco vai ao título da fila. O
   * F5 depois disso é uma carga do documento (a key da rota sobrevive no history.state) e não mexe
   * no foco.
   */
  @Test
  void chegadaNaFilaFocaOTituloERecargaNao(Participantes participantes) {
    Page page = encontrar(participantes, PERFIL_PRONTO, null, SEM_MOVIMENTO);
    AtomicBoolean entrou = new AtomicBoolean();
    page.route(
        "**/api/fila",
        rota -> {
          if ("POST".equals(rota.request().method())) {
            entrou.set(true);
          }
          if (entrou.get()) {
            json(rota, 200, NA_FILA);
          } else {
            rota.fallback();
          }
        });
    page.route("**/api/eventos*", rota -> {});

    entrarNaFila(page).click();

    Locator titulo =
        page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("Na fila"));
    assertThat(titulo).isFocused();
    page.reload();
    assertThat(titulo).isVisible();
    assertThat(titulo).not().isFocused();
  }

  /**
   * Abre Encontrar alguém com o perfil, a fila ({@code null} = fora dela), o movimento e a
   * localização respondidos pelo Playwright, e confere que a casca deixa um só {@code h1}.
   */
  private Page encontrar(
      Participantes participantes, String perfil, @Nullable String fila, String movimento) {
    ContaPagina conta =
        ContaPagina.de(
            Contas.comConta(
                participantes.novo(), contas.criar("Lua", NASCIMENTO_DE_ADULTO), raiz()));
    Page page = conta.page();
    page.route("**/api/perfil", rota -> json(rota, 200, perfil));
    page.route(
        "**/api/fila",
        rota -> {
          if (fila == null) {
            rota.fulfill(
                new Route.FulfillOptions()
                    .setStatus(404)
                    .setContentType("application/problem+json")
                    .setBody(FORA_DA_FILA));
          } else {
            json(rota, 200, fila);
          }
        });
    page.route("**/api/fila/movimento", rota -> json(rota, 200, movimento));
    page.route(
        "**/api/perfil/localizacao",
        rota -> json(rota, 200, "{\"consentida\":false,\"atualizadaEm\":null}"));
    conta.abrir(raiz() + "encontrar");
    assertThat(conta.heading("Encontrar alguém")).isVisible();
    assertThat(page.locator("h1")).hasCount(1);
    return page;
  }

  private static void json(Route rota, int status, String corpo) {
    rota.fulfill(
        new Route.FulfillOptions()
            .setStatus(status)
            .setContentType("application/json")
            .setBody(corpo));
  }

  private static Locator entrarNaFila(Page page) {
    return page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Entrar na fila"));
  }
}
