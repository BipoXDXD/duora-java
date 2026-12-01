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
// @DirtiesContext encerra o contexto; o limite de 20 salas ativas (LimitesSala) permanece.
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
  void conferirTransporteDaConta() {
    try {
      encontrosDaConta.forEach(EncontroDaContaPagina::semTransporteLegado);
    } finally {
      // O limite real é de dez encontros; não deixar um caso consumir a vaga do próximo.
      encontrosDaConta.forEach(encontro -> encontro.encerrar(raiz(porta)));
    }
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

    revelarComTelescopioEmC1(ana, bruno);

    // Telescópio em C1 aponta para o lado esquerdo do céu.
    assertThat(camada(ana)).hasAttribute("data-lado", "esquerdo");
    // 3 s até o primeiro e 5–7 s entre os seguintes: 60 s cobrem a sequência inteira (6 a 8).
    ana.page().clock().runFor(60_000);
    int lancados = lancados(ana);
    assertTrue(lancados >= 6 && lancados <= 8, "lançados: " + lancados);

    // Consultas seguintes (200 ou 304) mantêm a revelação sem relançar a sequência.
    for (int i = 0; i < 5; i++) {
      ana.page().clock().runFor(2_000);
      ana.page().waitForTimeout(150);
    }
    assertEquals(lancados, lancados(ana));
    assertThat(camada(ana)).hasAttribute("data-lado", "esquerdo");
  }

  @Test
  void movimentoReduzidoMostraRiscosParadosQueSomemAoAjustar(Participantes participantes) {
    TerracoPagina ana = participantes.novo(COM_SONDA);
    TerracoPagina bruno = participantes.novo(COM_SONDA);

    revelarComTelescopioEmC1(ana, bruno);

    assertThat(camada(ana)).hasAttribute("data-lado", "esquerdo");
    assertThat(camada(ana).locator(".meteoro-parado")).hasCount(4);
    assertEquals(0, lancados(ana));

    ana.pedirAjuste();
    bruno.aceitarAjuste();
    assertThat(camada(ana).locator(".meteoro")).hasCount(0);
    assertThat(camada(ana)).not().hasAttribute("data-lado", "esquerdo");
  }

  @Test
  void somLigadoParaQuandoAnaSaiDoTerraco(Participantes participantes) {
    TerracoPagina ana = participantes.novo(COM_SONDA);
    TerracoPagina bruno = participantes.novo(COM_SONDA);
    EncontroDaContaPagina encontroDaAna = entrarEmPar(ana, bruno, raiz(porta));

    Locator som = ana.botao("Som");
    som.click();
    assertThat(som).hasAttribute("aria-pressed", "true");
    ana.page().waitForFunction("() => window.__sonda.fontes.some((f) => f.loop && f.iniciada)");

    ana.sairDoTerraco();
    assertThat(encontroDaAna.tituloEncerrado()).isVisible();
    ana.page()
        .waitForFunction(
            "() => window.__sonda.fontes.filter((f) => f.loop).every((f) => f.parada)");
    // O botão fica oculto com a montagem (fora da árvore acessível): confere pelo id.
    assertThat(ana.page().locator("#som")).hasAttribute("aria-pressed", "false");
  }

  private void revelarComTelescopioEmC1(TerracoPagina ana, TerracoPagina bruno) {
    entrarEmPar(ana, bruno, raiz(porta));
    comporTerraco(ana, bruno);
    ana.confirmar();
    bruno.botaoPronto().click();
    assertThat(ana.app()).hasAttribute("data-momento", "noite");
  }

  private static Locator camada(TerracoPagina pagina) {
    return pagina.page().locator("#meteoros");
  }

  private static int lancados(TerracoPagina pagina) {
    return SondaDeAudio.lancados(pagina.page());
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
