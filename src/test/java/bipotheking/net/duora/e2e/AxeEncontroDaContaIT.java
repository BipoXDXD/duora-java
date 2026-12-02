package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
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
 * Axe nos estados autenticados reais, com foco e ações conferidos antes da varredura. Usa as tags
 * WCAG e exclusões decorativas do helper {@link Axe}, sem regras, máscaras ou baselines novos.
 * Conta, revogação e pareamento vêm dos serviços reais; nenhuma resposta de autorização é simulada.
 */
@Import(EncontrosDeTeste.class)
class AxeEncontroDaContaIT extends ContaE2eBase {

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
  @Autowired private Sessoes sessoes;

  @BeforeEach
  void prepararPresencaDaFixture() {
    entrega.esquecer();
  }

  @Test
  void contaAtivaSemEncontro204SemViolacoes(Participantes participantes) {
    TerracoPagina ana = comConta(participantes, comPerfil("Ana"));
    var transporte = transporte(ana);
    ana.page()
        .waitForResponse(
            resposta -> resposta.url().equals(raiz() + "api/encontro") && resposta.status() == 204,
            () -> transporte.abrir(raiz()));

    assertThat(titulo(ana.page(), "Você ainda não está em um encontro.")).isFocused();
    assertThat(link(ana.page(), "Encontrar pessoas")).hasAttribute("href", "/encontrar");
    assertSemControlesDoEncontro(ana);
    assertSemViolacoes(ana.page(), "encontro da conta: conta ativa sem encontro (204)");
    transporte.semTransporteLegado();
  }

  @Test
  void sessaoRevogada401SemViolacoes(Participantes participantes) {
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
            () -> sessoes.revogarTodas(contaDaAna.id()));

    // O 401 real confirma que só o par ainda autenticado pode cumprir a saída deste encontro.
    sessoesEncerradas.add(transporte);
    assertThat(titulo(ana.page(), "Sua sessão terminou.")).isFocused();
    assertThat(link(ana.page(), "Entrar de novo")).hasAttribute("href", "/entrar");
    assertSemControlesDoEncontro(ana);
    assertSemViolacoes(ana.page(), "encontro da conta: sessão revogada (401)");
    transporte.semTransporteLegado();
  }

  @Test
  void cenarioAtivoDoParAutenticadoSemViolacoes(Participantes participantes) {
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
    for (TerracoPagina pessoa : java.util.List.of(ana, bruno)) {
      assertThat(
              pessoa
                  .page()
                  .getByRole(
                      AriaRole.REGION,
                      new Page.GetByRoleOptions().setName("Suas peças").setExact(true)))
          .isVisible();
      assertThat(pessoa.botaoSair()).isVisible();
      assertThat(pessoa.page().getByRole(AriaRole.STATUS)).hasAttribute("aria-live", "polite");
      assertThat(pessoa.page().getByLabel("Seu apelido")).hasCount(0);
    }
    assertSemViolacoes(ana.page(), "encontro da conta: cenário ativo de Ana");
    assertSemViolacoes(bruno.page(), "encontro da conta: cenário ativo de Bruno");
    transporteDaAna.semTransporteLegado();
    transporteDoBruno.semTransporteLegado();
  }

  @Test
  void encontroComChatSemViolacoes(Participantes participantes) {
    ContaDeTeste contaDaAna = comPerfil("Ana");
    ContaDeTeste contaDoBruno = comPerfil("Bruno");
    encontros.parear(contaDaAna, contaDoBruno);
    TerracoPagina terracoAna = comConta(participantes, contaDaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaDoBruno);
    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.enviarMensagem("Olá! Link https://exemplo.com");
    assertThat(bruno.linkNaConversa("exemplo.com")).isVisible();

    assertSemViolacoes(bruno.page(), "encontro com chat");
  }

  @Test
  void avisoDeSaidaSemViolacoes(Participantes participantes) {
    ContaDeTeste contaDaAna = comPerfil("Ana");
    ContaDeTeste contaDoBruno = comPerfil("Bruno");
    encontros.parear(contaDaAna, contaDoBruno);
    TerracoPagina terracoAna = comConta(participantes, contaDaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaDoBruno);
    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.enviarMensagem("Veja https://exemplo.com");
    bruno.linkNaConversa("exemplo.com").click();
    assertThat(bruno.dialogoAvisoDeSaida()).isVisible();

    assertSemViolacoes(bruno.page(), "aviso de saída");
  }

  @Test
  void avisoDeImagensSemViolacoes(Participantes participantes) {
    ContaDeTeste contaDaAna = comPerfil("Ana");
    ContaDeTeste contaDoBruno = comPerfil("Bruno");
    encontros.parear(contaDaAna, contaDoBruno);
    TerracoPagina terracoAna = comConta(participantes, contaDaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaDoBruno);
    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();

    terracoAna.botao("Permitir imagens").click();
    assertThat(
            terracoAna
                .page()
                .getByRole(
                    AriaRole.DIALOG,
                    new Page.GetByRoleOptions()
                        .setName("Permitir envio de imagens")
                        .setExact(true)))
        .isVisible();

    assertSemViolacoes(ana.page(), "aviso de imagens");
  }

  @Test
  void decisaoSemViolacoes(Participantes participantes) {
    ContaDeTeste contaDaAna = comPerfil("Ana");
    ContaDeTeste contaDoBruno = comPerfil("Bruno");
    encontros.parear(contaDaAna, contaDoBruno);
    TerracoPagina terracoAna = comConta(participantes, contaDaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaDoBruno);
    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.pedirParaEncerrar();
    bruno.aceitarEncerramento();
    assertThat(ana.tituloDecisao()).isVisible();

    assertSemViolacoes(ana.page(), "decisão");
  }

  private EncontroDaContaPagina transporte(TerracoPagina pagina) {
    return paginas.computeIfAbsent(pagina, EncontroDaContaPagina::new);
  }

  private static void assertSemControlesDoEncontro(TerracoPagina pessoa) {
    assertThat(pessoa.botaoPronto()).hasCount(0);
    assertThat(pessoa.botaoSair()).hasCount(0);
    assertThat(pessoa.page().getByLabel("Seu apelido")).hasCount(0);
    assertThat(pessoa.page().getByRole(AriaRole.STATUS)).hasAttribute("aria-live", "polite");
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

  private static Locator titulo(Page pagina, String texto) {
    return pagina.getByRole(
        AriaRole.HEADING, new Page.GetByRoleOptions().setName(texto).setExact(true));
  }

  private static Locator link(Page pagina, String texto) {
    return pagina.getByRole(
        AriaRole.LINK, new Page.GetByRoleOptions().setName(texto).setExact(true));
  }
}
