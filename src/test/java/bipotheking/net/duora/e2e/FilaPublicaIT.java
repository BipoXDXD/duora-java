package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.FaixaEtaria;
import bipotheking.net.duora.perfil.Genero;
import bipotheking.net.duora.perfil.Intencao;
import bipotheking.net.duora.perfil.PausaDaConta;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.perfil.Preferencias;
import bipotheking.net.duora.perfil.Raio;
import bipotheking.net.duora.sala.Fila;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.assertions.LocatorAssertions;
import com.microsoft.playwright.assertions.PageAssertions;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * A fila pública de ponta a ponta: duas contas compatíveis são pareadas e abrem o terraço; as
 * incompatíveis esperam com o estado vazio dito sem enfeite; uma queda curta não tira ninguém da
 * fila; a conta pausada não entra.
 */
class FilaPublicaIT extends ContaE2eBase {

  static final String TEXTO_VAZIO =
      "Ninguém compatível agora. Fique nesta tela para encontrar alguém.";
  static final Preferencias SO_AMIZADE = preferencias(Intencao.AMIZADE, Optional.empty());

  private static final Preferencias SO_NAMORO =
      preferencias(Intencao.NAMORO, Optional.of(Genero.MULHER));
  private static final double ESPERA_DO_PAR_MS = 10_000;
  private static final long QUEDA_CURTA_MS = 5_000;

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private PausaDaConta pausa;
  @Autowired private Fila fila;

  /** Quem entrou na fila neste teste: sai no fim para não ser par de alguém do teste seguinte. */
  private final List<ContaId> criadas = new ArrayList<>();

  private final List<EncontroDaContaPagina> paginas = new ArrayList<>();

  /** O ciclo de 1 s deixa o par acontecer bem dentro da espera das asserções. */
  @DynamicPropertySource
  static void cicloCurto(DynamicPropertyRegistry registro) {
    registro.add("duora.pareamento.ciclo", () -> "PT1S");
  }

  @AfterEach
  void tirarDaFila() throws Throwable {
    List<Executable> etapas = new ArrayList<>();
    criadas.forEach(conta -> etapas.add(() -> fila.desistir(conta)));
    etapas.addAll(EncontroDaContaPagina.limpezas(paginas, raiz()));
    LimpezaDeJornada.executar(etapas);
  }

  @Test
  void doisCompativeisSaoPareadosEAbremOCenario(Participantes participantes) {
    EncontrarPagina ana = entrar(participantes, "Ana", SO_AMIZADE);
    EncontrarPagina bruno = entrar(participantes, "Bruno", SO_AMIZADE);

    ana.abrir(raiz()).entrarNaFilaPublica();
    bruno.abrir(raiz()).entrarNaFilaComParEsperando();

    assertNoTerracoCom(ana, "Bruno");
    assertNoTerracoCom(bruno, "Ana");
  }

  @Test
  void incompativeisNaoSaoPareados(Participantes participantes) {
    EncontrarPagina ana = entrar(participantes, "Ana", SO_AMIZADE);
    EncontrarPagina bia = entrar(participantes, "Bia", SO_NAMORO);

    ana.abrir(raiz()).entrarNaFilaPublica();
    bia.abrir(raiz()).entrarNaFilaPublica();
    ana.page().waitForTimeout(4_000);

    for (EncontrarPagina pessoa : List.of(ana, bia)) {
      assertThat(pessoa.estado()).hasText(TEXTO_VAZIO);
      assertThat(pessoa.textoDoEstado()).isEqualTo(TEXTO_VAZIO);
      assertThat(pessoa.page()).hasURL(raiz() + "encontrar/fila");
    }
  }

  @Test
  void reconexaoCurtaMantemNaFila(Participantes participantes) {
    EncontrarPagina ana = entrar(participantes, "Ana", SO_AMIZADE);
    EncontrarPagina bruno = entrar(participantes, "Bruno", SO_AMIZADE);
    ana.abrir(raiz()).entrarNaFilaPublica();
    assertThat(ana.estado()).hasText(TEXTO_VAZIO);

    long queda = System.currentTimeMillis();
    ana.page().context().setOffline(true);
    assertThat(ana.page().getByText("Conexão instável. Tentando reconectar…")).isVisible();
    ana.page().waitForTimeout(Math.max(0, QUEDA_CURTA_MS - (System.currentTimeMillis() - queda)));
    ana.page().context().setOffline(false);
    assertThat(ana.page().getByText("Conexão instável. Tentando reconectar…")).hasCount(0);

    bruno.abrir(raiz()).entrarNaFilaComParEsperando();

    assertNoTerracoCom(ana, "Bruno");
    assertNoTerracoCom(bruno, "Ana");
  }

  @Test
  void pausadaNaoEntraNaFila(Participantes participantes) {
    ContaDeTeste conta = novaConta("Ana", SO_AMIZADE);
    pausa.pausar(conta.id());
    EncontrarPagina ana = entrar(participantes, conta);

    ana.abrir(raiz());
    // Indisponível por aria-disabled: o Playwright só clica forçado, como quem toca o botão.
    ana.botaoEntrarNaFila().click(new Locator.ClickOptions().setForce(true));

    assertThat(ana.botaoEntrarNaFila()).hasAttribute("aria-disabled", "true");
    // Uma só vez: uma recusa da API repetiria a mensagem no alerta.
    assertThat(
            ana.page()
                .getByText(
                    "Sua conta está pausada. Volte a aparecer em Meu perfil para entrar na fila."))
        .hasCount(1);
    assertThat(ana.page()).hasURL(raiz() + "encontrar");
    assertThat(ana.page().request().get(raiz() + "api/fila").status()).isEqualTo(404);
  }

  /**
   * A pessoa saiu da fila para o encontro ({@code /encontro}) e vê o apelido de quem foi o par
   * dela.
   */
  private void assertNoTerracoCom(EncontrarPagina pessoa, String apelidoDoPar) {
    assertThat(pessoa.page())
        .hasURL(
            raiz() + "encontro", new PageAssertions.HasURLOptions().setTimeout(ESPERA_DO_PAR_MS));
    assertThat(new TerracoPagina(pessoa.page()).parceiro(apelidoDoPar))
        .isVisible(new LocatorAssertions.IsVisibleOptions().setTimeout(ESPERA_DO_PAR_MS));
  }

  private EncontrarPagina entrar(
      Participantes participantes, String apelido, Preferencias preferencias) {
    return entrar(participantes, novaConta(apelido, preferencias));
  }

  private EncontrarPagina entrar(Participantes participantes, ContaDeTeste conta) {
    TerracoPagina pagina = Contas.comConta(participantes.novo(), conta, raiz());
    paginas.add(new EncontroDaContaPagina(pagina));
    return EncontrarPagina.de(pagina);
  }

  /** Conta ativa com o perfil dado; sai da fila no fim do teste. */
  private ContaDeTeste novaConta(String apelido, Preferencias preferencias) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, preferencias, Optional.empty());
    criadas.add(conta.id());
    return conta;
  }

  private static Preferencias preferencias(Intencao intencao, Optional<Genero> genero) {
    return new Preferencias(
        EnumSet.of(intencao),
        FaixaEtaria.TODAS,
        Raio.SEM_LIMITE,
        false,
        genero,
        genero.isPresent() ? EnumSet.of(Genero.HOMEM) : EnumSet.noneOf(Genero.class));
  }
}
