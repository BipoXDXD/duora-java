package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C1;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C2;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.BANCO;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.TELESCOPIO;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.RequestOptions;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * O encontro do par usa a sessão da conta, do primeiro GET até a ação e a retomada. O isolamento
 * SQL da infraestrutura de jornadas cria e remove só o schema desta classe.
 */
@Import(EncontrosDeTeste.class)
class EncontroDaContaIT extends ContaE2eBase {

  private final Map<TerracoPagina, EncontroDaContaPagina> paginas = new LinkedHashMap<>();
  private final Set<EncontroDaContaPagina> sessoesEncerradas = new HashSet<>();

  @AfterEach
  void conferirEEncerrarEncontrosProprios() throws Throwable {
    var responsaveis =
        paginas.values().stream().filter(p -> !sessoesEncerradas.contains(p)).toList();
    LimpezaDeJornada.executar(
        EncontroDaContaPagina.limpezas(paginas.values(), responsaveis, raiz()));
  }

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private EncontrosDeTeste encontros;
  @Autowired private EntregaEspia entrega;

  @BeforeEach
  void prepararPresencaDaFixture() {
    entrega.esquecer();
  }

  @Test
  void parComContaCompoeERetomaSemCookieDeAssento(Participantes participantes) {
    ContaDeTeste contaDaAna = comPerfil("Ana");
    ContaDeTeste contaDoBruno = comPerfil("Bruno");
    encontros.parear(contaDaAna, contaDoBruno);
    TerracoPagina ana = comConta(participantes, contaDaAna);
    TerracoPagina bruno = comConta(participantes, contaDoBruno);
    var transporteDaAna = transporte(ana);
    var transporteDoBruno = transporte(bruno);

    transporteDaAna.abrir(raiz());
    transporteDoBruno.abrir(raiz());
    assertThat(ana.parceiro("Bruno")).isVisible();
    assertThat(bruno.parceiro("Ana")).isVisible();
    // A fixture pareia contas reais: o assento vem da ordem do par, não do apelido ou do cookie.
    boolean anaNoAssentoA = ana.itemDoInventario(TELESCOPIO).count() > 0;
    var peca = anaNoAssentoA ? TELESCOPIO : BANCO;
    var lugar = anaNoAssentoA ? C1 : C2;
    ana.colocar(peca, lugar, "Ana");

    assertThat(bruno.pecaNoTerraco(peca, "Ana", lugar)).isVisible();
    ana.page().reload();
    assertThat(ana.parceiro("Bruno")).isVisible();
    assertThat(ana.pecaNoTerraco(peca, "Ana", lugar)).isVisible();
    assertThat(ana.page()).hasURL(raiz() + "encontro");
    transporteDaAna.semTransporteLegado();
    transporteDoBruno.semTransporteLegado();
  }

  @Test
  void terceiraContaNaoLeNemMoveOEncontroDoPar(Participantes participantes) {
    ContaDeTeste ana = comPerfil("Ana");
    ContaDeTeste bruno = comPerfil("Bruno");
    encontros.parear(ana, bruno);
    TerracoPagina paginaDaAna = comConta(participantes, ana);
    TerracoPagina paginaDoBruno = comConta(participantes, bruno);
    paginaDaAna.abrir(raiz() + "encontro");
    paginaDoBruno.abrir(raiz() + "encontro");
    assertThat(paginaDaAna.parceiro("Bruno")).isVisible();
    assertThat(paginaDoBruno.parceiro("Ana")).isVisible();
    TerracoPagina cris = comConta(participantes, comPerfil("Cris"));
    var transporte = transporte(cris);

    transporte.abrir(raiz());

    assertThat(titulo(cris.page(), "Você ainda não está em um encontro.")).isFocused();
    assertThat(cris.parceiro("Ana")).hasCount(0);
    assertThat(cris.parceiro("Bruno")).hasCount(0);
    assertThat(cris.page().getByLabel("Seu apelido")).hasCount(0);
    APIResponse leitura = cris.page().request().get(raiz() + "api/encontro");
    assertThat(leitura.status()).isEqualTo(204);
    assertThat(leitura.body()).isEmpty();
    APIResponse acao =
        cris.page()
            .request()
            .post(
                raiz() + "api/encontro/pecas",
                RequestOptions.create()
                    .setHeader("X-Duora", "1")
                    .setData(Map.of("peca", "telescopio", "lugar", "C1", "versaoEsperada", 0)));
    assertThat(acao.status()).isEqualTo(404);
    assertThat(acao.text()).contains("FORA_DE_ENCONTRO").doesNotContain("Ana", "Bruno");
    transporte.semTransporteLegado();
  }

  @Test
  void logoutEReaberturaExigemSessaoSemFallbackAnonimo(Participantes participantes) {
    ContaDeTeste contaDaAna = comPerfil("Ana");
    ContaDeTeste contaDoBruno = comPerfil("Bruno");
    encontros.parear(contaDaAna, contaDoBruno);
    TerracoPagina bruno = comConta(participantes, contaDoBruno);
    bruno.abrir(raiz() + "encontro");
    TerracoPagina ana = comConta(participantes, contaDaAna);
    var transporte = transporte(ana);
    transporte.abrir(raiz());
    assertThat(ana.parceiro("Bruno")).isVisible();

    ana.page()
        .waitForResponse(
            resposta -> resposta.url().equals(raiz() + "api/encontro") && resposta.status() == 401,
            () -> {
              Page minhaConta = ana.page().context().newPage();
              try {
                minhaConta.navigate(raiz() + "conta");
                minhaConta
                    .getByRole(
                        AriaRole.BUTTON,
                        new Page.GetByRoleOptions().setName("Sair da conta").setExact(true))
                    .click();
                assertThat(minhaConta).hasURL(raiz() + "entrar");
              } finally {
                minhaConta.close();
              }
            });

    // O 401 real confirma que só o par ainda autenticado pode cumprir a saída deste encontro.
    sessoesEncerradas.add(transporte);
    assertThat(titulo(ana.page(), "Sua sessão terminou.")).isFocused();
    assertThat(ana.page().getByLabel("Seu apelido")).hasCount(0);
    assertThat(ana.botaoPronto()).hasCount(0);
    ana.page()
        .waitForResponse(
            resposta -> resposta.url().equals(raiz() + "api/encontro") && resposta.status() == 401,
            () -> transporte.abrir(raiz()));
    assertThat(titulo(ana.page(), "Sua sessão terminou.")).isFocused();
    assertThat(
            ana.page()
                .getByRole(
                    AriaRole.LINK,
                    new Page.GetByRoleOptions().setName("Entrar de novo").setExact(true)))
        .hasAttribute("href", "/entrar");
    assertThat(ana.page().getByLabel("Seu apelido")).hasCount(0);
    transporte.semTransporteLegado();
  }

  private ContaDeTeste comPerfil(String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    return conta;
  }

  private TerracoPagina comConta(Participantes participantes, ContaDeTeste conta) {
    TerracoPagina pagina = Contas.comConta(participantes.novo(), conta, raiz());
    transporte(pagina);
    return pagina;
  }

  private EncontroDaContaPagina transporte(TerracoPagina pagina) {
    return paginas.computeIfAbsent(pagina, EncontroDaContaPagina::new);
  }

  private static com.microsoft.playwright.Locator titulo(Page pagina, String texto) {
    return pagina.getByRole(
        AriaRole.HEADING, new Page.GetByRoleOptions().setName(texto).setExact(true));
  }
}
