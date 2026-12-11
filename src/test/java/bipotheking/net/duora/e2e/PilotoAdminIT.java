package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Console administrativa do piloto ({@code /admin/piloto} e {@code /admin/metricas}): controle de
 * capacidade e abertura de cadastro com persistência e trilha de auditoria, além da consulta de
 * métricas por período.
 */
@TestPropertySource(
    properties = {
      "duora.admin.emails=mod1@real.example,mod2@real.example",
      "duora.admin.sessao-maxima=PT12H",
      "duora.cadastro.aberto=false"
    })
class PilotoAdminIT extends ContaE2eBase {

  private static final LocalDate NASCIMENTO = LocalDate.of(1990, 4, 15);

  @Autowired private ContasDeTeste contas;

  @Test
  void naoAdminVeAcessoRestritoEmPilotoEMetricas(Participantes participantes) {
    ContaDeTeste comum = contas.criar("Comum", NASCIMENTO);
    AdminPagina painel =
        AdminPagina.de(Contas.comConta(participantes.novo(), comum, raiz()))
            .abrir(raiz() + "admin/piloto");
    assertThat(painel.titulo("Acesso restrito")).isVisible();

    painel.abrir(raiz() + "admin/metricas");
    assertThat(painel.titulo("Acesso restrito")).isVisible();
  }

  @Test
  void adminAlteraCapacidadeEAbreFechaCadastroComAuditoriaEPersistencia(
      Participantes participantes) {
    ContaDeTeste admin = contas.criarAdmin("mod1@real.example", "Admin Piloto");
    AdminPagina painel = AdminPagina.de(Contas.comConta(participantes.novo(), admin, raiz()));
    List<String> errosConsole = observarErros(painel.page());
    List<String> consultas = observarConsultas(painel.page());

    painel.abrir(raiz() + "admin/piloto");
    assertThat(painel.page().locator("h1")).isVisible();
    assertThat(painel.botao("Abrir cadastro")).isVisible();

    Locator campoCapacidade = campoCapacidade(painel.page());
    assertThat(campoCapacidade).hasValue("10");

    campoCapacidade.fill("5");
    painel
        .page()
        .waitForResponse(
            resposta ->
                resposta.url().endsWith("/api/admin/piloto/capacidade")
                    && "PUT".equals(resposta.request().method())
                    && resposta.status() == 204,
            () -> painel.botao("Salvar").click());

    aguardarConsultasDoPiloto(painel.page(), consultas, 2);
    painel.page().reload();
    assertThat(campoCapacidade(painel.page())).hasValue("5");

    painel.botao("Abrir cadastro").click();
    assertThat(painel.page().getByText("Abrir o cadastro para qualquer pessoa?")).isVisible();
    painel
        .page()
        .waitForResponse(
            resposta ->
                resposta.url().endsWith("/api/admin/piloto/cadastro")
                    && "PUT".equals(resposta.request().method())
                    && resposta.status() == 204,
            () -> confirmarCadastro(painel.page()));
    assertThat(painel.botao("Fechar cadastro")).isVisible();

    aguardarConsultasDoPiloto(painel.page(), consultas, 4);
    painel.page().reload();
    assertThat(painel.botao("Fechar cadastro")).isVisible();
    assertThat(campoCapacidade(painel.page())).hasValue("5");

    painel
        .page()
        .waitForResponse(
            resposta ->
                resposta.url().endsWith("/api/admin/piloto/cadastro")
                    && "PUT".equals(resposta.request().method())
                    && resposta.status() == 204,
            () -> {
              painel.botao("Fechar cadastro").click();
              Locator dialogo = painel.page().getByRole(AriaRole.DIALOG);
              if (dialogo.count() > 0 && dialogo.first().isVisible()) {
                confirmarNoDialogo(dialogo.first());
              }
            });
    assertThat(painel.botao("Abrir cadastro")).isVisible();

    painel.irPara("Auditoria");
    assertThat(painel.titulo("Trilha de auditoria")).isVisible();
    assertThat(painel.page().locator("body")).containsText("Capacidade alterada");
    assertThat(painel.page().locator("body")).containsText("Cadastro alterado");
    assertThat(painel.page().locator("body")).containsText("5");
    assertThat(errosConsole).isEmpty();
  }

  @Test
  void adminAlternaPeriodosDeMetricasEVeCriterioETabelaSemErros(Participantes participantes) {
    ContaDeTeste admin = contas.criarAdmin("mod2@real.example", "Admin Metricas");
    AdminPagina painel = AdminPagina.de(Contas.comConta(participantes.novo(), admin, raiz()));
    List<String> errosConsole = observarErros(painel.page());
    List<String> chamadasMetricas = new ArrayList<>();
    painel
        .page()
        .onResponse(resposta -> {
          if (resposta.url().contains("/api/admin/metricas") && resposta.status() == 200) {
            chamadasMetricas.add(resposta.url());
          }
        });

    painel.abrir(raiz() + "admin/metricas");
    assertThat(painel.page().locator("h1")).isVisible();
    assertThat(painel.page().getByRole(AriaRole.TABLE)).isVisible();
    assertThat(painel.page().locator("body"))
        .containsText(
            Pattern.compile(
                "(AMOSTRA_INSUFICIENTE|Amostra insuficiente)", Pattern.CASE_INSENSITIVE));

    for (String dias : List.of("7", "14", "30")) {
      Locator botaoPeriodo =
          painel
              .page()
              .getByRole(
                  AriaRole.BUTTON,
                  new Page.GetByRoleOptions()
                      .setName(
                          Pattern.compile("^" + dias + "\\s*(d|dias)$", Pattern.CASE_INSENSITIVE)));
      botaoPeriodo.click();
      assertThat(painel.page().getByRole(AriaRole.TABLE)).isVisible();
    }

    assertThat(chamadasMetricas.size()).isGreaterThanOrEqualTo(2);
    assertThat(chamadasMetricas).allMatch(url -> url.contains("de=") && url.contains("ate="));
    assertThat(errosConsole).isEmpty();
  }

  private static Locator campoCapacidade(Page page) {
    return page.getByRole(AriaRole.SPINBUTTON)
        .or(page.locator("input[inputmode='numeric']"))
        .first();
  }

  private static void confirmarCadastro(Page page) {
    Locator dialogo = page.getByRole(AriaRole.DIALOG);
    if (dialogo.count() > 0 && dialogo.first().isVisible()) {
      confirmarNoDialogo(dialogo.first());
      return;
    }
    page.getByRole(
            AriaRole.BUTTON,
            new Page.GetByRoleOptions()
                .setName(Pattern.compile("^(Confirmar|Abrir cadastro|Sim.*)$")))
        .first()
        .click();
  }

  private static void confirmarNoDialogo(Locator dialogo) {
    dialogo
        .getByRole(
            AriaRole.BUTTON,
            new Locator.GetByRoleOptions().setName(Pattern.compile("^(?!Cancelar$).+")))
        .first()
        .click();
  }

  /** Caminho de cada GET que terminou, na ordem em que terminaram. */
  private static List<String> observarConsultas(Page page) {
    List<String> consultas = new ArrayList<>();
    page.onRequestFinished(pedido -> {
      if ("GET".equals(pedido.method())) {
        consultas.add(URI.create(pedido.url()).getPath());
      }
    });
    return consultas;
  }

  /**
   * A tela consulta o estado e as métricas ao abrir e de novo depois de salvar. Recarregar a página
   * antes do fim aborta a consulta, e o WebKit relata o aborto como {@code pageerror}.
   */
  private static void aguardarConsultasDoPiloto(Page page, List<String> consultas, int vezes) {
    page.waitForCondition(() ->
        Collections.frequency(consultas, "/api/admin/piloto") >= vezes
            && Collections.frequency(consultas, "/api/admin/metricas") >= vezes);
  }

  private static List<String> observarErros(Page page) {
    List<String> erros = new ArrayList<>();
    page.onPageError(erro -> erros.add("pageerror: " + erro));
    page.onConsoleMessage(mensagem -> {
      if ("error".equals(mensagem.type())) {
        erros.add("console.error: " + mensagem.text());
      }
    });
    return erros;
  }
}
