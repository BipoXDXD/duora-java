package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import com.microsoft.playwright.options.AriaRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * Mesma jornada real nos três motores escolhidos pelo perfil e2e; sem substituir HTTP de produto.
 */
@Import(ConexoesDeTeste.class)
class ConexoesIT extends ContaE2eBase {
  @Autowired private ConexoesDeTeste conexoes;

  @Test
  void conversaPersisteNaRecargaEPerfilELinksFuncionamPeloTeclado(Participantes participantes) {
    var cenario = conexoes.criar();
    ConexoesPagina ana = comConta(participantes, cenario.ana()).abrirLista(raiz());
    ConexoesPagina bia =
        comConta(participantes, cenario.bia()).abrirConversa(raiz(), cenario.conexao());
    assertThat(ana.titulo("Conexões")).isVisible();
    assertSemViolacoes(ana.page(), "conexões: lista real");
    ana.pessoa("Bia").focus();
    ana.pessoa("Bia").press("Enter");
    assertThat(ana.titulo("Conversa com Bia")).isFocused();
    ana.campo().fill("Olá, Bia. Veja https://example.com/conversa");
    ana.campo().press(Navegador.TAB);
    assertThat(ana.botao("Enviar")).isFocused();
    ana.botao("Enviar").press("Enter");
    assertThat(ana.campo()).hasValue("");
    assertThat(bia.mensagens()).containsText("Olá, Bia. Veja");
    bia.page().reload();
    assertThat(bia.mensagens()).containsText("Olá, Bia. Veja");
    assertThat(bia.mensagens().getByRole(AriaRole.LISTITEM)).hasCount(1);
    assertSemViolacoes(bia.page(), "conexão: conversa recuperada");

    bia.botao("example.com").focus();
    bia.botao("example.com").press("Enter");
    assertThat(bia.dialogo("Você vai sair do Duora")).isVisible();
    assertThat(bia.botao("Voltar")).isFocused();
    assertThat(bia.link("Abrir example.com")).hasAttribute("href", "https://example.com/conversa");
    assertThat(bia.link("Abrir example.com"))
        .hasAttribute("rel", "noopener noreferrer nofollow ugc");
    assertThat(bia.link("Abrir example.com")).hasAttribute("target", "_blank");
    assertSemViolacoes(bia.page(), "conexão: aviso de link");
    bia.page().keyboard().press("Escape");
    assertThat(bia.dialogo("Você vai sair do Duora")).not().isVisible();
    assertThat(bia.botao("example.com")).isFocused();

    bia.link("Ver perfil").focus();
    bia.link("Ver perfil").press("Enter");
    assertThat(bia.titulo("Ana")).isFocused();
    bia.page().reload();
    assertThat(bia.titulo("Ana")).isVisible();
    assertSemViolacoes(bia.page(), "conexão: perfil autorizado");
    bia.link("Voltar à conversa").click();
    assertThat(bia.mensagens()).containsText("Olá, Bia. Veja");
  }

  @Test
  void bloquearRevogaConversaEPerfilDoOutroSemExporOMotivo(Participantes participantes) {
    var cenario = conexoes.criar();
    ConexoesPagina ana =
        comConta(participantes, cenario.ana()).abrirConversa(raiz(), cenario.conexao());
    ConexoesPagina bia =
        comConta(participantes, cenario.bia()).abrirConversa(raiz(), cenario.conexao());
    ana.enviar("Conteúdo privado antes da revogação");
    assertThat(bia.mensagens()).containsText("Conteúdo privado antes da revogação");
    bia.botao("Bloquear").click();
    assertThat(bia.botao("Cancelar")).isFocused();
    assertSemViolacoes(bia.page(), "conexão: confirmação de bloqueio");
    bia.botao("Confirmar bloqueio").click();
    assertThat(ana.indisponivel()).isVisible();
    assertThat(ana.page().locator("body"))
        .not()
        .containsText("Conteúdo privado antes da revogação");
    assertThat(ana.page().locator("body")).not().containsText("bloque");
    assertThat(ana.campo()).hasCount(0);
    ana.page().reload();
    assertThat(ana.indisponivel()).isVisible();
    ana.abrirPerfil(raiz(), cenario.conexao());
    assertThat(ana.indisponivel()).isVisible();
    assertThat(ana.titulo("Bia")).hasCount(0);
    assertSemViolacoes(ana.page(), "conexão: indisponível após bloqueio");
  }

  @Test
  void desfazerPedeConfirmacaoEPermiteCancelarPeloTeclado(Participantes participantes) {
    var cenario = conexoes.criar();
    ConexoesPagina ana =
        comConta(participantes, cenario.ana()).abrirConversa(raiz(), cenario.conexao());
    ConexoesPagina bia =
        comConta(participantes, cenario.bia()).abrirConversa(raiz(), cenario.conexao());
    ana.enviar("A conversa continua enquanto não confirmar");
    assertThat(bia.mensagens()).containsText("A conversa continua enquanto não confirmar");
    ana.botao("Desfazer conexão").focus();
    ana.botao("Desfazer conexão").press("Enter");
    assertThat(ana.dialogo("Desfazer conexão?")).isVisible();
    assertThat(ana.botao("Cancelar")).isFocused();
    ana.page().keyboard().press("Escape");
    assertThat(ana.dialogo("Desfazer conexão?")).not().isVisible();
    assertThat(ana.botao("Desfazer conexão")).isFocused();
    assertThat(bia.mensagens()).containsText("A conversa continua enquanto não confirmar");
    ana.botao("Desfazer conexão").press("Enter");
    assertSemViolacoes(ana.page(), "conexão: confirmação de desfazer");
    ana.botao("Desfazer").click();
    assertThat(bia.indisponivel()).isVisible();
    assertThat(bia.page().locator("body"))
        .not()
        .containsText("A conversa continua enquanto não confirmar");
    bia.page().reload();
    assertThat(bia.indisponivel()).isVisible();
  }

  private ConexoesPagina comConta(Participantes participantes, ContaDeTeste conta) {
    return new ConexoesPagina(Contas.comConta(participantes.novo(), conta, raiz()));
  }
}
