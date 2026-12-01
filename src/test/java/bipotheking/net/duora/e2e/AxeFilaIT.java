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
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Varredura do axe-core ({@link Axe}) em cada estado da tela Na fila, um teste por estado. A fila,
 * o movimento e a localização vêm do Playwright, e o {@code /api/eventos} também: por padrão o
 * pedido fica sem resposta (o canal segue conectando, sem aviso de conexão), e os estados do canal
 * vêm de um {@code text/event-stream} fixo. Os avisos do navegador são simulados por script antes
 * da carga: nenhum dos três motores concede notificação sem interação.
 */
class AxeFilaIT extends ContaE2eBase {

  private static final LocalDate NASCIMENTO_DE_ADULTO = LocalDate.of(1990, 5, 10);

  private static final String VAZIA =
      """
      {"situacao":"AGUARDANDO_COMPATIVEL","desde":"2026-11-28T12:00:00Z","posicao":null,\
      "estimativaMinutos":null,"encontroId":null,"cenario":null}\
      """;

  private static final String CAPACIDADE_CHEIA =
      """
      {"situacao":"AGUARDANDO_VAGA","desde":"2026-11-28T12:00:00Z","posicao":3,\
      "estimativaMinutos":4,"encontroId":null,"cenario":null}\
      """;

  private static final String PAREADO =
      """
      {"situacao":"PAREADO","desde":"2026-11-28T12:00:00Z","posicao":null,\
      "estimativaMinutos":null,"encontroId":"0193a1b2-0000-7000-8000-000000000001",\
      "cenario":"terraco"}\
      """;

  private static final String FORA_DA_FILA =
      """
      {"type":"about:blank","title":"Fora da fila","status":404,"codigo":"FORA_DA_FILA",\
      "mensagem":"Você não está na fila."}\
      """;

  private static final String MOVIMENTO = "{\"esperaTipicaMinutos\":3,\"horasDePico\":[]}";

  /** O stream abre e fecha; o navegador só tenta de novo daqui a 10 min: fica reconectando. */
  private static final String STREAM_QUE_FECHA = "retry: 600000\n\n";

  private static final String STREAM_SUBSTITUIDO = "event: stream.substituido\ndata: {}\n\n";

  /**
   * Garante a Push API e a Notification para os avisos não caírem em "indisponível" num motor sem
   * elas.
   */
  private static final String APIS_DE_PUSH =
      """
      if (typeof PushManager === 'undefined') { window.PushManager = function PushManager() {}; }
      if (typeof Notification === 'undefined') {
        window.Notification = { permission: 'default', requestPermission: async () => 'default' };
      }
      """;

  /** Permissão concedida e uma inscrição neste navegador: os avisos estão ativos. */
  private static final String AVISOS_ATIVOS =
      APIS_DE_PUSH
          + """
          Object.defineProperty(Notification, 'permission', { configurable: true, get: () => 'granted' });
          const inscricao = {
            endpoint: 'https://push.exemplo.invalid/inscricao',
            toJSON: () => ({ endpoint: 'https://push.exemplo.invalid/inscricao',
              keys: { p256dh: 'p256dh', auth: 'auth' } }),
            unsubscribe: async () => true,
          };
          navigator.serviceWorker.getRegistration = async () =>
            ({ pushManager: { getSubscription: async () => inscricao } });
          """;

  /** A pessoa bloqueou as notificações do site antes. */
  private static final String AVISOS_BLOQUEADOS =
      APIS_DE_PUSH
          + "Object.defineProperty(Notification, 'permission',"
          + " { configurable: true, get: () => 'denied' });";

  @Autowired private ContasDeTeste contas;

  @Test
  void filaVaziaComPushDesligado(Participantes participantes) {
    Page page = fila(participantes, VAZIA, null, pagina -> {}, false);
    assertThat(estado(page))
        .hasText("Ninguém compatível agora. Fique nesta tela para encontrar alguém.");
    assertThat(ativarAvisos(page)).hasCount(0);
    assertSemViolacoes(page, "fila: push desligado no servidor");
  }

  @Test
  void filaVaziaSemAvisos(Participantes participantes) {
    Page page = fila(participantes, VAZIA, pagina -> {});

    assertThat(estado(page))
        .hasText("Ninguém compatível agora. Fique nesta tela ou ative os avisos.");
    assertThat(ativarAvisos(page)).isVisible();
    assertSemViolacoes(page, "fila: vazia sem avisos");
  }

  @Test
  void filaVaziaComAvisos(Participantes participantes) {
    Page page = fila(participantes, VAZIA, pagina -> pagina.addInitScript(AVISOS_ATIVOS));

    assertThat(estado(page))
        .hasText(
            "Ninguém compatível agora. Se você sair, avisamos quando alguém compatível estiver"
                + " esperando.No máximo um aviso por dia, nunca entre 22h e 8h.");
    assertThat(ativarAvisos(page)).hasCount(0);
    assertSemViolacoes(page, "fila: vazia com avisos");
  }

  @Test
  void filaCapacidadeCheia(Participantes participantes) {
    Page page = fila(participantes, CAPACIDADE_CHEIA, pagina -> {});

    assertThat(estado(page))
        .hasText(
            "Todos os encontros estão ocupados. Você é a 3ª pessoa na fila. Tempo estimado: cerca"
                + " de 4 min.");
    assertSemViolacoes(page, "fila: capacidade cheia");
  }

  /** O assento fica sem resposta até o timeout; a varredura cobre a abertura enquanto espera. */
  @Test
  void filaPareado(Participantes participantes) {
    Page page =
        fila(
            participantes,
            PAREADO,
            pagina -> pagina.route("**/api/encontros/*/assento", rota -> {}));

    assertThat(estado(page)).hasText("Encontramos alguém. Abrindo o encontro…");
    assertThat(page).hasTitle("Encontramos alguém · Duora");
    assertSemViolacoes(page, "fila: pareado");
  }

  @Test
  void filaReconectando(Participantes participantes) {
    Page page = fila(participantes, VAZIA, STREAM_QUE_FECHA, pagina -> {});

    assertThat(page.getByText("Conexão instável. Tentando reconectar…")).isVisible();
    assertSemViolacoes(page, "fila: reconectando");
  }

  @Test
  void filaSubstituida(Participantes participantes) {
    Page page = fila(participantes, VAZIA, STREAM_SUBSTITUIDO, pagina -> {});

    assertThat(page.getByText("A fila está aberta em outra aba.")).isVisible();
    assertThat(
            page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Usar esta aba")))
        .isVisible();
    assertSemViolacoes(page, "fila: substituída");
  }

  @Test
  void foraDaFila(Participantes participantes) {
    Page page = fila(participantes, null, pagina -> {});

    assertThat(page.getByText("Você não está mais na fila.")).isVisible();
    assertThat(
            page.getByRole(
                AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Entrar na fila de novo")))
        .isVisible();
    assertSemViolacoes(page, "fila: fora da fila");
  }

  @Test
  void avisosNegados(Participantes participantes) {
    Page page = fila(participantes, VAZIA, pagina -> pagina.addInitScript(AVISOS_BLOQUEADOS));
    page.route(
        "**/api/push/chave-publica",
        rota ->
            rota.fulfill(
                new Route.FulfillOptions()
                    .setStatus(200)
                    .setContentType("application/json")
                    .setBody("{\"chave\":\"BChaveVapidFicticiaParaOTeste\"}")));

    ativarAvisos(page).click();

    assertThat(page.getByTestId("resultado-dos-avisos"))
        .hasText(
            "Os avisos estão bloqueados neste navegador. Libere as notificações do Duora nas"
                + " configurações do navegador.");
    assertSemViolacoes(page, "fila: avisos negados");
  }

  private Page fila(Participantes participantes, @Nullable String fila, Consumer<Page> preparar) {
    return fila(participantes, fila, null, preparar);
  }

  /**
   * Abre Na fila com a fila ({@code null} = fora dela), o movimento, a localização e o stream
   * ({@code null} = sem resposta) respondidos pelo Playwright, e confere que a casca deixa um só
   * {@code h1}.
   */
  private Page fila(
      Participantes participantes,
      @Nullable String fila,
      @Nullable String stream,
      Consumer<Page> preparar) {
    return fila(participantes, fila, stream, preparar, true);
  }

  private Page fila(
      Participantes participantes,
      @Nullable String fila,
      @Nullable String stream,
      Consumer<Page> preparar,
      boolean pushLigado) {
    ContaPagina conta =
        ContaPagina.de(
            Contas.comConta(
                participantes.novo(preparar), contas.criar("Lua", NASCIMENTO_DE_ADULTO), raiz()));
    Page page = conta.page();
    page.route(
        "**/api/push/chave-publica",
        rota ->
            responder(
                rota,
                pushLigado ? 200 : 404,
                "application/json",
                pushLigado ? "{\"chave\":\"BChaveVapidFicticiaParaOTeste\"}" : "{}"));
    page.route(
        "**/api/fila",
        rota -> {
          if (fila == null) {
            responder(rota, 404, "application/problem+json", FORA_DA_FILA);
          } else {
            responder(rota, 200, "application/json", fila);
          }
        });
    page.route(
        "**/api/fila/movimento", rota -> responder(rota, 200, "application/json", MOVIMENTO));
    page.route(
        "**/api/perfil/localizacao",
        rota ->
            responder(
                rota, 200, "application/json", "{\"consentida\":false,\"atualizadaEm\":null}"));
    page.route(
        "**/api/eventos*",
        rota -> {
          if (stream != null) {
            responder(rota, 200, "text/event-stream", stream);
          }
        });
    conta.abrir(raiz() + "encontrar/fila");
    assertThat(conta.heading("Na fila")).isVisible();
    assertThat(page.locator("h1")).hasCount(1);
    return page;
  }

  private static void responder(Route rota, int status, String tipo, String corpo) {
    rota.fulfill(new Route.FulfillOptions().setStatus(status).setContentType(tipo).setBody(corpo));
  }

  private static Locator estado(Page page) {
    return page.getByRole(
        AriaRole.STATUS, new Page.GetByRoleOptions().setName("Estado da fila").setExact(true));
  }

  private static Locator ativarAvisos(Page page) {
    return page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Ativar avisos"));
  }
}
