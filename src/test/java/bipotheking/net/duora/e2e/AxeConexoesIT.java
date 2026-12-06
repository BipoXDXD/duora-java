package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import bipotheking.net.duora.conexao.ConexoesDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import com.microsoft.playwright.options.ReducedMotion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(ConexoesDeTeste.class)
class AxeConexoesIT extends ContaE2eBase {
  @Autowired private ConexoesDeTeste conexoes;

  @Test
  void listaOcultasPreferenciasEProximoPassoNoMobile(Participantes participantes) {
    var c = conexoes.criar();
    var terraco =
        Contas.comConta(participantes.novo(390, 844, ReducedMotion.REDUCE), c.ana(), raiz());
    var ana = new ConversaEstendidaPagina(terraco);
    ana.nucleo().abrirLista(raiz());
    assertThat(ana.nucleo().pessoa("Bia")).isVisible();
    assertSemViolacoes(ana.page(), "conexões: lista mobile");
    ana.nucleo().botao("Conversas ocultas").click();
    assertThat(ana.ocultas()).isVisible();
    assertSemViolacoes(ana.page(), "conexões: seção oculta mobile");
    ana.abrir(raiz(), c.conexao());
    assertThat(ana.convidar()).isVisible();
    assertSemViolacoes(ana.page(), "conexões: sugestão mobile");
    ana.abrirOpcoes();
    assertThat(ana.avisos()).isChecked();
    assertSemViolacoes(ana.page(), "conexões: opções mobile");
    ana.nucleo().link("Ver perfil").click();
    assertThat(ana.nucleo().titulo("Bia")).isVisible();
    assertSemViolacoes(ana.page(), "conexões: perfil mobile");
  }
}
