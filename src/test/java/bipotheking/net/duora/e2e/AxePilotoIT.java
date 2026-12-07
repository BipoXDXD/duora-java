package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/**
 * Varredura WCAG 2.2 AA (axe-core) e conferência de ausência de rolagem horizontal em mobile
 * ({@code 390x844}) em {@code /admin/piloto}, {@code /admin/metricas} e na tela de decisão com
 * {@code FeedbackTela}.
 */
@Import(EncontrosDeTeste.class)
@TestPropertySource(
    properties = {"duora.admin.emails=mod1@real.example", "duora.admin.sessao-maxima=PT12H"})
class AxePilotoIT extends ContaE2eBase {

  private static final String PERGUNTA_FEEDBACK =
      "Você gostaria de fazer algo assim de novo com alguém?";
  private static final String CONFIRMACAO_FEEDBACK =
      "Recebemos sua resposta. Ela ajuda a melhorar o Duora.";

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private EncontrosDeTeste encontros;

  private final Map<TerracoPagina, EncontroDaContaPagina> paginas = new LinkedHashMap<>();

  @AfterEach
  void limpar() throws Throwable {
    LimpezaDeJornada.executar(EncontroDaContaPagina.limpezas(paginas.values(), raiz()));
  }

  @Test
  void telasAdminDoPilotoEMetricasPassamNoAxeDesktopECelularSemOverflow(
      Participantes participantes) {
    ContaDeTeste admin = contas.criarAdmin("mod1@real.example", "Moderador");

    AdminPagina desktop =
        AdminPagina.de(Contas.comConta(participantes.novo(), admin, raiz()))
            .abrir(raiz() + "admin/piloto");
    assertThat(desktop.page().locator("h1")).isVisible();
    assertThat(desktop.botao("Salvar")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-piloto");

    desktop.abrir(raiz() + "admin/metricas");
    assertThat(desktop.page().locator("h1")).isVisible();
    assertThat(desktop.page().getByRole(AriaRole.TABLE)).isVisible();
    assertSemViolacoes(desktop.page(), "admin-metricas");

    AdminPagina celular =
        AdminPagina.de(Contas.comConta(participantes.novoCelular(), admin, raiz()));
    for (String rota : List.of("admin/piloto", "admin/metricas")) {
      celular.abrir(raiz() + rota);
      assertThat(celular.page().locator("h1")).isVisible();
      if ("admin/piloto".equals(rota)) {
        assertThat(celular.botao("Salvar")).isVisible();
      } else {
        assertThat(celular.page().getByRole(AriaRole.TABLE)).isVisible();
      }
      assertSemOverflowHorizontal(celular.page(), rota);
      assertSemViolacoes(celular.page(), "mobile-" + rota.replace('/', '-'));
    }
  }

  @Test
  void decisaoComFeedbackPassaNoAxeDesktopECelularSemOverflow(Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    encontros.parear(contaAna, contaBruno);

    TerracoPagina terracoAna = comConta(participantes.novo(), contaAna);
    TerracoPagina terracoBruno = comConta(participantes.novoCelular(), contaBruno);
    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.pedirParaEncerrar();
    bruno.aceitarEncerramento();
    assertThat(ana.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(bruno.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(ana.tituloDecisao()).isVisible();
    assertThat(bruno.tituloDecisao()).isVisible();

    ana.votarSim();
    assertThat(ana.page().getByText(PERGUNTA_FEEDBACK, new Page.GetByTextOptions().setExact(true)))
        .isVisible();
    assertSemViolacoes(ana.page(), "decisao-feedback-formulario");

    ana.page()
        .getByRole(AriaRole.RADIO, new Page.GetByRoleOptions().setName("Sim").setExact(true))
        .check();
    ana.cenario().botao("Enviar").click();
    assertThat(
            ana.page().getByText(CONFIRMACAO_FEEDBACK, new Page.GetByTextOptions().setExact(true)))
        .isVisible();
    assertSemViolacoes(ana.page(), "decisao-feedback-enviado");

    bruno.votarNao();
    assertThat(
            bruno.page().getByText(PERGUNTA_FEEDBACK, new Page.GetByTextOptions().setExact(true)))
        .isVisible();
    assertSemOverflowHorizontal(bruno.page(), "encontros/decisao-feedback");
    assertSemViolacoes(bruno.page(), "mobile-decisao-feedback-formulario");
  }

  private ContaDeTeste criarConta(String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    return conta;
  }

  private TerracoPagina comConta(TerracoPagina pagina, ContaDeTeste conta) {
    TerracoPagina autenticada = Contas.comConta(pagina, conta, raiz());
    paginas.put(autenticada, new EncontroDaContaPagina(autenticada));
    return autenticada;
  }

  private static void assertSemOverflowHorizontal(Page page, String rota) {
    String excesso =
        (String)
            page.evaluate(
                """
                () => {
                  const raiz = document.documentElement;
                  return raiz.scrollWidth <= raiz.clientWidth
                      ? "" : `scrollWidth ${raiz.scrollWidth} > clientWidth ${raiz.clientWidth}`;
                }
                """);
    assertThat(excesso).as("overflow horizontal em %s", rota).isEmpty();
  }
}
