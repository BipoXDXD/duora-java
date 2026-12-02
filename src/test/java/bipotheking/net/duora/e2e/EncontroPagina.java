package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.FilePayload;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Page Object do encontro completo (cabeçalho de segurança, chat com links, imagens borradas e
 * decisão pós-encontro): interage só por papéis, rótulos e textos acessíveis.
 */
final class EncontroPagina {

  private final TerracoPagina cenario;

  private EncontroPagina(TerracoPagina cenario) {
    this.cenario = cenario;
  }

  static EncontroPagina de(TerracoPagina cenario) {
    return new EncontroPagina(cenario);
  }

  TerracoPagina cenario() {
    return cenario;
  }

  Page page() {
    return cenario.page();
  }

  EncontroPagina abrir(String raiz) {
    cenario.abrir(raiz + "encontro");
    return this;
  }

  Locator conversa() {
    return page()
        .getByRole(AriaRole.REGION, new Page.GetByRoleOptions().setName("Conversa").setExact(true));
  }

  Locator campoMensagem() {
    return page().getByLabel("Mensagem", new Page.GetByLabelOptions().setExact(true));
  }

  void enviarMensagem(String texto) {
    campoMensagem().fill(texto);
    cenario.botao("Enviar").click();
    assertThat(campoMensagem()).hasValue("");
  }

  Locator abaConversa() {
    return page()
        .getByRole(AriaRole.TAB, new Page.GetByRoleOptions().setName(Pattern.compile("^Conversa")));
  }

  Locator linkNaConversa(String dominio) {
    return conversa()
        .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName(dominio).setExact(true));
  }

  Locator dialogoAvisoDeSaida() {
    return page()
        .getByRole(
            AriaRole.DIALOG,
            new Page.GetByRoleOptions().setName("Você vai sair do Duora").setExact(true));
  }

  Locator linkAbrirExterno(String dominio) {
    return dialogoAvisoDeSaida()
        .getByRole(
            AriaRole.LINK,
            new Locator.GetByRoleOptions().setName("Abrir " + dominio).setExact(true));
  }

  void voltarDoAvisoDeSaida() {
    dialogoAvisoDeSaida()
        .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Voltar").setExact(true))
        .click();
  }

  Locator botaoEnviarImagem() {
    return cenario.botao("Enviar imagem");
  }

  void permitirImagens() {
    cenario.botao("Permitir imagens").click();
    Locator dialogo =
        page()
            .getByRole(
                AriaRole.DIALOG,
                new Page.GetByRoleOptions().setName("Permitir envio de imagens").setExact(true));
    assertThat(dialogo).isVisible();
    dialogo.getByRole(AriaRole.CHECKBOX).check();
    dialogo
        .getByRole(
            AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Permitir").setExact(true))
        .click();
    assertThat(dialogo).hasCount(0);
  }

  void desligarImagens() {
    cenario.botao("Desligar imagens").click();
  }

  void enviarImagem(String nomeArquivo, String mimeType, byte[] bytes) {
    page()
        .getByLabel("Escolher imagem", new Page.GetByLabelOptions().setExact(true))
        .setInputFiles(new FilePayload(nomeArquivo, mimeType, bytes));
  }

  Locator imagemBorrada() {
    return conversa()
        .getByRole(
            AriaRole.IMG,
            new Locator.GetByRoleOptions()
                .setName("Imagem enviada na conversa, borrada até você escolher ver")
                .setExact(true));
  }

  Locator imagemNitida() {
    return conversa()
        .getByRole(
            AriaRole.IMG,
            new Locator.GetByRoleOptions().setName("Imagem enviada na conversa").setExact(true));
  }

  void verImagem() {
    conversa()
        .getByRole(
            AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ver imagem").setExact(true))
        .click();
  }

  void denunciarImagem(String rotuloMotivo) {
    conversa()
        .getByRole(
            AriaRole.BUTTON,
            new Locator.GetByRoleOptions().setName("Denunciar imagem").setExact(true))
        .click();
    concluirDenuncia(rotuloMotivo, null);
  }

  void pedirParaEncerrar() {
    cenario.botao("Pedir para encerrar").click();
  }

  void aceitarEncerramento() {
    cenario.botao("Encerrar").click();
  }

  void sairUnilateral() {
    cenario.botao("Sair").click();
    cenario.botao("Sair agora").click();
  }

  void denunciar(String rotuloMotivo, @Nullable String detalhe) {
    cenario.botao("Denunciar").click();
    concluirDenuncia(rotuloMotivo, detalhe);
  }

  private void concluirDenuncia(String rotuloMotivo, @Nullable String detalhe) {
    Locator dialogo = page().getByRole(AriaRole.DIALOG);
    assertThat(dialogo).isVisible();
    dialogo
        .getByRole(
            AriaRole.RADIO, new Locator.GetByRoleOptions().setName(rotuloMotivo).setExact(true))
        .check();
    if (detalhe != null) {
      dialogo.getByRole(AriaRole.TEXTBOX).fill(detalhe);
    }
    dialogo
        .getByRole(
            AriaRole.BUTTON,
            new Locator.GetByRoleOptions().setName("Enviar denúncia").setExact(true))
        .click();
  }

  void bloquear() {
    cenario.botao("Bloquear").click();
    Locator dialogo = page().getByRole(AriaRole.DIALOG);
    assertThat(dialogo).isVisible();
    dialogo
        .getByRole(
            AriaRole.BUTTON,
            new Locator.GetByRoleOptions().setName("Confirmar bloqueio").setExact(true))
        .click();
  }

  Locator tituloDecisao() {
    return page()
        .getByRole(
            AriaRole.HEADING,
            new Page.GetByRoleOptions()
                .setName(Pattern.compile("^Quer continuar a conversa com .+\\?$")));
  }

  Locator tituloConectaram() {
    return page()
        .getByRole(
            AriaRole.HEADING,
            new Page.GetByRoleOptions().setName("Vocês se conectaram.").setExact(true));
  }

  Locator respostaRegistrada(String apelidoPar) {
    return page()
        .getByText(
            "Resposta registrada. Se for mútuo, " + apelidoPar + " aparece nas suas conexões.",
            new Page.GetByTextOptions().setExact(true));
  }

  void votarSim() {
    cenario.botao("Sim, quero me conectar").click();
  }

  void votarNao() {
    cenario.botao("Agora não").click();
  }

  void votarOutroEncontro() {
    cenario.botao("Topo outro encontro antes de decidir").click();
  }
}
