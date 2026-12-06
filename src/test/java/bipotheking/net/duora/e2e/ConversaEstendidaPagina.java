package bipotheking.net.duora.e2e;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.util.UUID;

/** Rascunho E5: promover somente depois do checkpoint N6 e do repasse. */
final class ConversaEstendidaPagina {
  private final ConexoesPagina nucleo;

  ConversaEstendidaPagina(TerracoPagina pagina) {
    nucleo = new ConexoesPagina(pagina);
  }

  Page page() {
    return nucleo.page();
  }

  ConexoesPagina nucleo() {
    return nucleo;
  }

  ConversaEstendidaPagina abrir(String raiz, UUID conexao) {
    nucleo.abrirConversa(raiz, conexao);
    return this;
  }

  Locator opcoes() {
    return nucleo.botao("Opções da conversa");
  }

  Locator grupo() {
    return page()
        .getByRole(
            AriaRole.GROUP,
            new Page.GetByRoleOptions().setName("Preferências da conversa").setExact(true));
  }

  Locator avisos() {
    return grupo()
        .getByRole(
            AriaRole.SWITCH,
            new Locator.GetByRoleOptions().setName("Avisos desta conversa").setExact(true));
  }

  Locator preferencia(String acao) {
    return grupo()
        .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName(acao).setExact(true));
  }

  void abrirOpcoes() {
    opcoes().click();
  }

  Locator ocultas() {
    return page().locator("#conversas-ocultas");
  }

  Locator pessoaOculta(String apelido) {
    return ocultas()
        .getByRole(AriaRole.LINK)
        .filter(
            new Locator.FilterOptions()
                .setHas(page().getByText(apelido, new Page.GetByTextOptions().setExact(true))));
  }

  Locator convidar() {
    return nucleo.botao("Convidar");
  }

  Locator entrarNoConvite() {
    return nucleo
        .mensagens()
        .getByRole(
            AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Entrar").setExact(true));
  }
}
