package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import com.microsoft.playwright.options.ReducedMotion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/** Sem serviço de push externo: o despacho/claim é coberto pela fixture de duas JVMs. */
@Import(ConexoesDeTeste.class)
class AvisosDeConversaIT extends ContaE2eBase {
  @Autowired private ConexoesDeTeste conexoes;

  @Test
  void tecladoMobilePreservaAcoesEFoco(Participantes participantes) {
    var c = conexoes.criar();
    var terraco =
        Contas.comConta(participantes.novo(390, 844, ReducedMotion.REDUCE), c.ana(), raiz());
    var ana = new ConversaEstendidaPagina(terraco).abrir(raiz(), c.conexao());
    ana.opcoes().focus();
    ana.opcoes().press("Enter");
    ana.preferencia("Ocultar conversa").focus();
    ana.preferencia("Ocultar conversa").press(Navegador.TAB);
    assertThat(ana.avisos()).isFocused();
    assertThat(ana.avisos()).not().hasAttribute("aria-disabled", "true");
    assertThat(ana.avisos()).isChecked();
    var resposta =
        ana.page()
            .waitForResponse(
                r ->
                    r.request().method().equals("PUT")
                        && r.url().endsWith("/api/conexoes/" + c.conexao() + "/avisos"),
                () -> ana.avisos().press("Space"));
    assertThat(resposta.status()).isEqualTo(204);
    assertThat(ana.avisos()).not().isChecked();
    assertThat(ana.avisos()).not().hasAttribute("aria-disabled", "true");
    ana.page().keyboard().press("Escape");
    assertThat(ana.grupo()).hasCount(0);
    assertThat(ana.opcoes()).isFocused();
    ana.nucleo().campo().fill("Mensagem no celular");
    ana.nucleo().campo().focus();
    // Ocupação de viewport equivale ao espaço do teclado; não é prova de IME/aparelho físico.
    ana.page().setViewportSize(390, 520);
    ana.nucleo().campo().scrollIntoViewIfNeeded();
    assertThat(ana.nucleo().campo()).isInViewport();
    ana.nucleo().botao("Bloquear").scrollIntoViewIfNeeded();
    assertThat(ana.nucleo().botao("Bloquear")).isInViewport();
    ana.page().setViewportSize(390, 844);
    ana.page().reload();
    ana.abrirOpcoes();
    assertThat(ana.avisos()).not().isChecked();
    assertSemViolacoes(ana.page(), "avisos: mobile e escolhas privadas");
  }
}
