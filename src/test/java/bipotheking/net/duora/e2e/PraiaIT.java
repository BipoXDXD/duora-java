package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Cenarios.ANA;
import static bipotheking.net.duora.e2e.Cenarios.BRUNO;
import static bipotheking.net.duora.e2e.PraiaPagina.NOME_CENARIO;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.CADEIRA;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.CESTA;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.FOGUEIRA;
import static bipotheking.net.duora.e2e.PraiaPagina.Peca.VIOLAO;
import static bipotheking.net.duora.e2e.SondaDeAudio.COM_SONDA;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C1;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C2;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.L1;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.L2;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.R2;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import com.microsoft.playwright.Locator;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Jornada E2E completa de dois navegadores na {@code praia}: abertura {@code acender-junto} com
 * duas tochas, colocação de cadeira, fogueira e secundárias, sugestão/sinal, confirmação, revelação
 * com {@code ladoCadeira}, fogueira, violão e frases de relação, e encerramento.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "duora.cenarios.abertura.maximo=PT90S")
class PraiaIT extends ContaE2eBase {

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  private final List<EncontroDaContaPagina> encontros = new ArrayList<>();

  @AfterEach
  void limparEncontros() throws Throwable {
    LimpezaDeJornada.executar(EncontroDaContaPagina.limpezas(encontros, raiz()));
  }

  @Test
  void jornadaCompletaNaPraiaComAberturaSinalRevelacaoEEncerramento(Participantes participantes) {
    TerracoPagina baseAna = autenticar(participantes.novo(COM_SONDA), ANA);
    TerracoPagina baseBruno = autenticar(participantes.novo(), BRUNO);
    PraiaPagina ana = PraiaPagina.de(baseAna);
    PraiaPagina bruno = PraiaPagina.de(baseBruno);

    String convite = EncontrarPagina.de(baseAna).abrir(raiz()).criarConvite(NOME_CENARIO);
    EncontrarPagina.de(baseBruno).abrirConvite(convite).entrarNoEncontro();

    // Abertura acender-junto com duas tochas
    assertThat(ana.botaoDaTocha()).isVisible();
    assertThat(bruno.botaoDaTocha()).isVisible();
    assertThat(ana.itemDoInventario(CADEIRA)).isHidden();
    assertThat(bruno.itemDoInventario(FOGUEIRA)).isHidden();

    PraiaPagina.passarAbertura(ana, bruno);
    assertThat(ana.luzDasTochas()).hasCount(2);
    assertThat(bruno.luzDasTochas()).hasCount(2);

    // Montagem: cadeira, fogueira e secundárias
    ana.colocar(CADEIRA, C1, ANA);
    assertThat(bruno.pecaNaPraia(CADEIRA, ANA, C1)).isVisible();
    bruno.colocar(FOGUEIRA, C2, BRUNO);
    assertThat(ana.pecaNaPraia(FOGUEIRA, BRUNO, C2)).isVisible();
    ana.colocar(VIOLAO, L2, ANA);
    assertThat(bruno.pecaNaPraia(VIOLAO, ANA, L2)).isVisible();
    bruno.colocar(CESTA, R2, BRUNO);
    assertThat(ana.pecaNaPraia(CESTA, BRUNO, R2)).isVisible();

    // Sugestão/sinal: Bruno sugere mover o violão de Ana para L1; Ana aceita
    bruno.pecaNaPraia(VIOLAO, ANA, L2).click();
    bruno.destinoSugerivel(VIOLAO, L1).click();
    assertThat(baseAna.aviso()).hasText("Bruno sugeriu mover o violão: fundo, à esquerda.");
    ana.botaoMover(VIOLAO, L1).click();
    assertThat(ana.pecaNaPraia(VIOLAO, ANA, L1)).isVisible();
    assertThat(bruno.pecaNaPraia(VIOLAO, ANA, L1)).isVisible();

    // Pronto e revelação (com verificação das notas do violão e efeitos)
    ana.confirmar();
    baseAna
        .page()
        .waitForRequest(
            "**/assets/cenarios/praia/audio/violao-notas.mp3", () -> bruno.botaoPronto().click());
    baseAna.page().waitForFunction("() => window.__sonda.fontes.some((f) => f.iniciada)");

    for (TerracoPagina pessoa : List.of(baseAna, baseBruno)) {
      assertThat(pessoa.app()).hasAttribute("data-momento", "noite");
      assertThat(pessoa.tituloDoResultado())
          .hasText("Um fim de tarde de violão e cesta de piquenique");
      Locator texto = pessoa.page().locator("#resultado-texto");
      assertThat(texto).containsText("virada para o mar do lado esquerdo");
      assertThat(texto).containsText("O violão acompanha quem descansa na cadeira.");
      assertThat(texto).containsText("A cesta ficou perto da fogueira, pronta para dividir.");
    }
    assertThat(baseAna.page().locator("[data-efeito=brasas]")).hasCount(1);
    assertThat(baseAna.page().locator("[data-efeito=tremular]")).hasCount(1);
    assertThat(baseAna.page().locator("[data-efeito=brilho-piso]")).hasCount(1);
    assertThat(baseAna.page().locator("[data-efeito=brilho]")).hasCount(2);

    // Encerramento em comum acordo leva à decisão
    EncontroPagina encontroAna = EncontroPagina.de(baseAna);
    EncontroPagina encontroBruno = EncontroPagina.de(baseBruno);
    encontroAna.pedirParaEncerrar();
    encontroBruno.aceitarEncerramento();
    assertThat(baseAna.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(baseBruno.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(encontroAna.tituloDecisao()).isVisible();
    assertThat(encontroBruno.tituloDecisao()).isVisible();
  }

  private TerracoPagina autenticar(TerracoPagina pagina, String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    Contas.comConta(pagina, conta, raiz());
    encontros.add(new EncontroDaContaPagina(pagina));
    return pagina;
  }
}
