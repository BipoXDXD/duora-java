package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Cenarios.ANA;
import static bipotheking.net.duora.e2e.Cenarios.BRUNO;
import static bipotheking.net.duora.e2e.Cenarios.comporTerraco;
import static bipotheking.net.duora.e2e.Cenarios.raiz;
import static bipotheking.net.duora.e2e.SondaDeAudio.COM_SONDA;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.options.ReducedMotion;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Revelação vista por Ana: meteoros do lado do telescópio (com e sem movimento reduzido) e o som
 * opcional, que precisa parar quando a sessão termina. O relógio do Playwright adianta a sequência
 * de meteoros sem sleep real; o servidor é o de verdade.
 */
// Contexto novo não apaga as salas no PostgreSQL: o isolamento entre classes depende do schema.
// @DirtiesContext encerra o contexto; o limite real de encontros permanece; o teardown devolve só
// as vagas da própria jornada.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(NavegadorExtension.class)
class RevelacaoIT {

  @Value("${local.server.port}")
  private int porta;

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  private final List<EncontroDaContaPagina> encontrosDaConta = new ArrayList<>();

  @AfterEach
  void conferirTransporteDaConta() throws Throwable {
    LimpezaDeJornada.executar(EncontroDaContaPagina.limpezas(encontrosDaConta, raiz(porta)));
  }

  @Test
  void meteorosCruzamOLadoDoTelescopioUmaVezSemRecomecarComOPolling(Participantes participantes) {
    TerracoPagina ana =
        participantes.novo(
            1440,
            900,
            ReducedMotion.NO_PREFERENCE,
            COM_SONDA.andThen(page -> page.clock().install()));
    TerracoPagina bruno = participantes.novo(COM_SONDA);

    entrarEmPar(ana, bruno, raiz(porta));
    ana.botao("Som").click();
    ana.page().waitForFunction("() => window.__sonda.fontes.some((f) => f.loop && f.iniciada)");
    comporTerraco(ana, bruno);
    ana.confirmar();
    bruno.botaoPronto().click();
    assertThat(ana.app()).hasAttribute("data-momento", "noite");

    // Telescópio em C1 aponta para o lado esquerdo do céu.
    assertThat(ana.page().locator("#resultado-texto")).containsText("lado esquerdo");
    // 3 s até o primeiro e 5,4 s entre os seguintes: 60 s cobrem a sequência inteira (até 8).
    ana.page().clock().runFor(60_000);
    int lancados = meteorosSonoros(ana);
    assertTrue(lancados >= 6 && lancados <= 8, "lançados: " + lancados);

    // Consultas seguintes (200 ou 304) mantêm a revelação sem relançar a sequência.
    for (int i = 0; i < 5; i++) {
      ana.page().clock().runFor(2_000);
      ana.page().waitForTimeout(150);
    }
    assertEquals(lancados, meteorosSonoros(ana));
    assertThat(ana.page().locator("#resultado-texto")).containsText("lado esquerdo");
  }

  @Test
  void movimentoReduzidoNaoLancaMeteorosAnimadosEVoltaAoCrepusculoAoAjustar(
      Participantes participantes) {
    TerracoPagina ana = participantes.novo(COM_SONDA);
    TerracoPagina bruno = participantes.novo(COM_SONDA);

    entrarEmPar(ana, bruno, raiz(porta));
    ana.botao("Som").click();
    ana.page().waitForFunction("() => window.__sonda.fontes.some((f) => f.loop && f.iniciada)");
    comporTerraco(ana, bruno);
    ana.confirmar();
    bruno.botaoPronto().click();
    assertThat(ana.app()).hasAttribute("data-momento", "noite");

    assertThat(ana.page().locator("#resultado-texto")).containsText("lado esquerdo");
    assertEquals(0, meteorosSonoros(ana));

    ana.pedirAjuste();
    bruno.aceitarAjuste();
    assertThat(ana.app()).hasAttribute("data-momento", "crepusculo");
    assertEquals(0, meteorosSonoros(ana));
  }

  @Test
  void somLigadoParaQuandoAnaSaiDoTerraco(Participantes participantes) {
    TerracoPagina ana = participantes.novo(COM_SONDA);
    TerracoPagina bruno = participantes.novo(COM_SONDA);
    entrarEmPar(ana, bruno, raiz(porta));

    Locator som = ana.botao("Som");
    som.click();
    assertThat(som).hasAttribute("aria-pressed", "true");
    ana.page().waitForFunction("() => window.__sonda.fontes.some((f) => f.loop && f.iniciada)");

    ana.sairDoTerraco();
    assertThat(ana.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(ana.page().locator("#som")).hasCount(0);
    assertThat(EncontroPagina.de(ana).tituloDecisao()).isVisible();
  }

  private static int meteorosSonoros(TerracoPagina pagina) {
    int naoLoop =
        ((Number)
                pagina
                    .page()
                    .evaluate(
                        "() => window.__sonda.fontes.filter((f) => !f.loop && f.iniciada).length"))
            .intValue();
    return Math.max(0, naoLoop - 1);
  }

  /** Contas e perfis reais; o convite dá A à criadora e B a quem entra, como a jornada exige. */
  private EncontroDaContaPagina entrarEmPar(TerracoPagina ana, TerracoPagina bruno, String raiz) {
    EncontroDaContaPagina encontroDaAna = autenticar(ana, ANA);
    EncontroDaContaPagina encontroDoBruno = autenticar(bruno, BRUNO);
    EncontroDaContaPagina.entrarEmPar(encontroDaAna, encontroDoBruno, raiz);
    return encontroDaAna;
  }

  private EncontroDaContaPagina autenticar(TerracoPagina pagina, String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    Contas.comConta(pagina, conta, raiz(porta));
    EncontroDaContaPagina encontro = new EncontroDaContaPagina(pagina);
    encontrosDaConta.add(encontro);
    return encontro;
  }
}
