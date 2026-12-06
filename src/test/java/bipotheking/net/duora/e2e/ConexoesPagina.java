package bipotheking.net.duora.e2e;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.util.UUID;

/** Percurso de conexões por papéis, rótulos e textos visíveis. */
final class ConexoesPagina {
  private final Page page;

  ConexoesPagina(TerracoPagina pagina) {
    this.page = pagina.page();
  }

  Page page() {
    return page;
  }

  ConexoesPagina abrirLista(String raiz) {
    page.navigate(raiz + "conexoes");
    return this;
  }

  ConexoesPagina abrirConversa(String raiz, UUID conexao) {
    page.navigate(raiz + "conexoes/" + conexao);
    return this;
  }

  ConexoesPagina abrirPerfil(String raiz, UUID conexao) {
    page.navigate(raiz + "conexoes/" + conexao + "/perfil");
    return this;
  }

  Locator titulo(String nome) {
    return page.getByRole(
        AriaRole.HEADING, new Page.GetByRoleOptions().setName(nome).setExact(true));
  }

  Locator pessoa(String apelido) {
    return page.getByRole(AriaRole.LINK)
        .filter(
            new Locator.FilterOptions()
                .setHas(page.getByText(apelido, new Page.GetByTextOptions().setExact(true))));
  }

  Locator campo() {
    return page.getByLabel("Mensagem", new Page.GetByLabelOptions().setExact(true));
  }

  Locator mensagens() {
    return page.getByRole(
        AriaRole.LIST, new Page.GetByRoleOptions().setName("Mensagens").setExact(true));
  }

  Locator botao(String nome) {
    return page.getByRole(
        AriaRole.BUTTON, new Page.GetByRoleOptions().setName(nome).setExact(true));
  }

  Locator link(String nome) {
    return page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName(nome).setExact(true));
  }

  Locator dialogo(String nome) {
    return page.getByRole(
        AriaRole.DIALOG, new Page.GetByRoleOptions().setName(nome).setExact(true));
  }

  Locator indisponivel() {
    return page.getByText(
        "Esta conexão não está mais disponível.", new Page.GetByTextOptions().setExact(true));
  }

  void enviar(String texto) {
    campo().fill(texto);
    botao("Enviar").click();
  }
}
