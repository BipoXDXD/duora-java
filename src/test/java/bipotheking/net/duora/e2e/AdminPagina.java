package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import org.jspecify.annotations.Nullable;

/**
 * Page Object fino da console administrativa ({@code /admin/**}): interage exclusivamente por
 * papéis ARIA, rótulos e textos acessíveis.
 */
final class AdminPagina {

  private final TerracoPagina cenario;

  private AdminPagina(TerracoPagina cenario) {
    this.cenario = cenario;
  }

  static AdminPagina de(TerracoPagina cenario) {
    return new AdminPagina(cenario);
  }

  TerracoPagina cenario() {
    return cenario;
  }

  Page page() {
    return cenario.page();
  }

  AdminPagina abrir(String url) {
    cenario.abrir(url);
    return this;
  }

  Locator titulo(String texto) {
    return page()
        .getByRole(
            AriaRole.HEADING,
            new Page.GetByRoleOptions().setName(texto).setLevel(1).setExact(true));
  }

  Locator navegacao() {
    return page()
        .getByRole(
            AriaRole.NAVIGATION,
            new Page.GetByRoleOptions().setName("Navegação administrativa").setExact(true));
  }

  void irPara(String rotulo) {
    navegacao()
        .getByRole(AriaRole.LINK, new Locator.GetByRoleOptions().setName(rotulo).setExact(true))
        .click();
  }

  Locator botao(String nome) {
    return page()
        .getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(nome).setExact(true));
  }

  Locator dialogo(String titulo) {
    return page()
        .getByRole(AriaRole.DIALOG, new Page.GetByRoleOptions().setName(titulo).setExact(true));
  }

  void confirmarNoDialogo(
      String tituloDialogo, String nomeBotaoConfirmacao, @Nullable String nota) {
    Locator dialog = dialogo(tituloDialogo);
    assertThat(dialog).isVisible();
    if (nota != null) {
      dialog
          .getByLabel(
              "Nota interna (nunca enviada ao usuário)",
              new Locator.GetByLabelOptions().setExact(true))
          .fill(nota);
    }
    dialog
        .getByRole(
            AriaRole.BUTTON,
            new Locator.GetByRoleOptions().setName(nomeBotaoConfirmacao).setExact(true))
        .click();
  }
}
