package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(ConexoesDeTeste.class)
class PreferenciasDeConversaIT extends ContaE2eBase {
  @Autowired private ConexoesDeTeste conexoes;

  @Test
  void ocultarMensagemNovaEMostrarPreservamContadorEEscolhaPrivada(Participantes participantes) {
    var c = conexoes.criar();
    var ana = pagina(participantes, c.ana()).abrir(raiz(), c.conexao());
    var bia = pagina(participantes, c.bia()).abrir(raiz(), c.conexao());
    ana.abrirOpcoes();
    assertThat(ana.preferencia("Ocultar conversa")).not().hasAttribute("aria-disabled", "true");
    ana.preferencia("Ocultar conversa").click();
    assertThat(ana.opcoes()).isFocused();
    ana.nucleo().abrirLista(raiz());
    assertThat(ana.nucleo().pessoa("Bia")).hasCount(0);

    bia.nucleo().enviar("Mensagem da conversa oculta");
    bia.abrirOpcoes();
    assertThat(bia.preferencia("Ocultar conversa")).isVisible();
    assertThat(bia.avisos()).isChecked();
    ana.nucleo().botao("Conversas ocultas").click();
    assertThat(ana.pessoaOculta("Bia")).containsText("1 não lida");
    ana.page().reload();
    assertThat(ana.nucleo().pessoa("Bia")).hasCount(0);
    ana.nucleo().botao("Conversas ocultas").click();
    assertThat(ana.pessoaOculta("Bia")).containsText("1 não lida");

    ana.pessoaOculta("Bia").click();
    assertThat(ana.nucleo().mensagens()).containsText("Mensagem da conversa oculta");
    ana.abrirOpcoes();
    ana.preferencia("Mostrar conversa").click();
    ana.nucleo().abrirLista(raiz());
    assertThat(ana.nucleo().pessoa("Bia")).isVisible();
  }

  @Test
  void avisosEOcultacaoPersistemSoParaQuemEscolheu(Participantes participantes) {
    var c = conexoes.criar();
    var ana = pagina(participantes, c.ana()).abrir(raiz(), c.conexao());
    var bia = pagina(participantes, c.bia()).abrir(raiz(), c.conexao());
    ana.abrirOpcoes();
    assertThat(ana.avisos()).not().hasAttribute("aria-disabled", "true");
    desligarAvisos(ana, c.conexao());
    assertThat(ana.avisos()).not().isChecked();
    assertThat(ana.avisos()).not().hasAttribute("aria-disabled", "true");
    ana.preferencia("Ocultar conversa").click();
    ana.page().reload();
    ana.abrirOpcoes();
    assertThat(ana.avisos()).not().isChecked();
    assertThat(ana.preferencia("Mostrar conversa")).isVisible();
    bia.page().reload();
    bia.abrirOpcoes();
    assertThat(bia.avisos()).isChecked();
    assertThat(bia.preferencia("Ocultar conversa")).isVisible();
  }

  @Test
  void abasDaMesmaContaSincronizamAvisosSemMudarParceiro(Participantes participantes) {
    var c = conexoes.criar();
    var ana = pagina(participantes, c.ana()).abrir(raiz(), c.conexao());
    var outraAba = pagina(participantes, c.ana()).abrir(raiz(), c.conexao());
    var bia = pagina(participantes, c.bia()).abrir(raiz(), c.conexao());
    for (var pagina : java.util.List.of(ana, outraAba, bia)) pagina.abrirOpcoes();
    assertThat(ana.avisos()).not().hasAttribute("aria-disabled", "true");
    desligarAvisos(ana, c.conexao());
    assertThat(outraAba.avisos()).not().isChecked();
    assertThat(bia.avisos()).isChecked();
  }

  private void desligarAvisos(ConversaEstendidaPagina pagina, UUID conexao) {
    assertThat(pagina.avisos()).isChecked();
    var resposta =
        pagina
            .page()
            .waitForResponse(
                r ->
                    r.request().method().equals("PUT")
                        && r.url().endsWith("/api/conexoes/" + conexao + "/avisos"),
                () -> pagina.avisos().click());
    assertThat(resposta.status()).isEqualTo(204);
    assertThat(pagina.avisos()).not().isChecked();
  }

  private ConversaEstendidaPagina pagina(Participantes participantes, ContaDeTeste conta) {
    return new ConversaEstendidaPagina(Contas.comConta(participantes.novo(), conta, raiz()));
  }
}
