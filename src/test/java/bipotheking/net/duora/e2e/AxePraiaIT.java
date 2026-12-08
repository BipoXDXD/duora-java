package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static bipotheking.net.duora.e2e.Cenarios.ANA;
import static bipotheking.net.duora.e2e.Cenarios.BRUNO;
import static bipotheking.net.duora.e2e.PraiaPagina.NOME_CENARIO;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.CADEIRA;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.CESTA;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.FOGUEIRA;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.GUARDA_SOL;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C1;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C2;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.L2;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.R1;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Varredura WCAG 2.2 AA ({@code axe-core}) na {@code praia} em desktop {@code 1440×900} e celular
 * {@code 390×844}: montagem, com peças e revelado.
 */
class AxePraiaIT extends ContaE2eBase {

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  private final List<EncontroDaContaPagina> encontros = new ArrayList<>();

  @AfterEach
  void limparEncontros() throws Throwable {
    LimpezaDeJornada.executar(EncontroDaContaPagina.limpezas(encontros, raiz()));
  }

  @Test
  void desktopSemViolacoesNaPraia(Participantes participantes) {
    auditarPraia(participantes.novo(), participantes.novo(), "desktop");
  }

  @Test
  void celularSemViolacoesNaPraia(Participantes participantes) {
    auditarPraia(participantes.novoCelular(), participantes.novo(), "celular");
  }

  private void auditarPraia(TerracoPagina baseAna, TerracoPagina baseBruno, String perfil) {
    autenticar(baseAna, ANA);
    autenticar(baseBruno, BRUNO);
    PraiaPagina ana = PraiaPagina.de(baseAna);
    PraiaPagina bruno = PraiaPagina.de(baseBruno);

    String convite = EncontrarPagina.de(baseAna).abrir(raiz()).criarConvite(NOME_CENARIO);
    EncontrarPagina.de(baseBruno).abrirConvite(convite).entrarNoEncontro();
    assertThat(ana.itemDoInventario(CADEIRA)).isVisible();

    assertSemViolacoes(baseAna.page(), "praia montagem (" + perfil + ")");

    ana.colocar(CADEIRA, C1, ANA);
    assertThat(bruno.pecaNaPraia(CADEIRA, ANA, C1)).isVisible();
    bruno.colocar(FOGUEIRA, C2, BRUNO);
    assertThat(ana.pecaNaPraia(FOGUEIRA, BRUNO, C2)).isVisible();
    ana.colocar(GUARDA_SOL, L2, ANA);
    assertThat(bruno.pecaNaPraia(GUARDA_SOL, ANA, L2)).isVisible();
    bruno.colocar(CESTA, R1, BRUNO);
    assertThat(ana.pecaNaPraia(CESTA, BRUNO, R1)).isVisible();

    assertSemViolacoes(baseAna.page(), "praia com peças (" + perfil + ")");

    ana.confirmar();
    bruno.botaoPronto().click();
    assertThat(baseAna.app()).hasAttribute("data-momento", "noite");

    assertSemViolacoes(baseAna.page(), "praia revelado (" + perfil + ")");
  }

  private void autenticar(TerracoPagina pagina, String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    Contas.comConta(pagina, conta, raiz());
    encontros.add(new EncontroDaContaPagina(pagina));
  }
}
