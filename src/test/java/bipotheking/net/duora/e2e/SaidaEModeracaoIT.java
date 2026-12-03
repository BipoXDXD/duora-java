package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.sala.Fila;
import com.microsoft.playwright.options.AriaRole;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Saída unilateral, denúncia e bloqueio de ponta a ponta (Foco 6): quem sofre denúncia/bloqueio não
 * recebe o motivo e os dois nunca mais são pareados ou conectados.
 */
@Import(EncontrosDeTeste.class)
class SaidaEModeracaoIT extends ContaE2eBase {

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private EncontrosDeTeste encontros;
  @Autowired private Conexoes conexoes;
  @Autowired private VetosDePar vetos;
  @Autowired private Fila fila;

  private final List<ContaId> criadas = new ArrayList<>();
  private final Map<TerracoPagina, EncontroDaContaPagina> paginas = new LinkedHashMap<>();

  @DynamicPropertySource
  static void cicloCurto(DynamicPropertyRegistry registro) {
    registro.add("duora.pareamento.ciclo", () -> "PT1S");
  }

  @AfterEach
  void limpar() throws Throwable {
    List<Executable> etapas = new ArrayList<>();
    criadas.forEach(id -> etapas.add(() -> fila.desistir(id)));
    etapas.addAll(EncontroDaContaPagina.limpezas(paginas.values(), raiz()));
    LimpezaDeJornada.executar(etapas);
  }

  @Test
  void sairUnilateralEncerraParaOsDoisSemRevelarMotivo(Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    encontros.parear(contaAna, contaBruno);
    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);

    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.sairUnilateral();
    assertThat(ana.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(bruno.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(bruno.page().locator("body")).not().containsText("saiu");
  }

  @Test
  void denunciaEncerraSemAvisarMotivoEImpedeConexao(Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    encontros.parear(contaAna, contaBruno);
    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);

    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.denunciar("Assédio ou ofensa", "Comportamento ofensivo no chat");
    assertThat(ana.page()).hasURL(raiz() + "encontrar?aviso=denuncia");
    assertThat(ana.page().getByRole(AriaRole.STATUS)).hasText("Denúncia enviada.");

    assertThat(bruno.tituloDecisao()).isVisible();
    assertThat(bruno.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(bruno.page().locator("body")).not().containsText("denúnc");
    bruno.votarSim();
    assertThat(bruno.respostaRegistrada("Ana")).isVisible();
    assertThat(bruno.tituloConectaram()).hasCount(0);
    assertThat(conexoes.ativaEntre(contaAna.id(), contaBruno.id())).isEmpty();
    assertThat(vetos.motivo(ParDeContas.de(contaAna.id(), contaBruno.id())))
        .contains(MotivoVeto.DENUNCIA);
  }

  @Test
  void bloqueioEncerraEImpedeNovoPareamentoNaFila(Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    encontros.parear(contaAna, contaBruno);
    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);

    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.bloquear();
    assertThat(ana.page()).hasURL(raiz() + "encontrar?aviso=bloqueio");
    assertThat(ana.page().getByRole(AriaRole.STATUS)).hasText("Pessoa bloqueada.");

    assertThat(bruno.tituloDecisao()).isVisible();
    assertThat(bruno.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(bruno.page().locator("body")).not().containsText("bloque");
    bruno.votarSim();
    assertThat(bruno.tituloConectaram()).hasCount(0);
    assertThat(conexoes.ativaEntre(contaAna.id(), contaBruno.id())).isEmpty();
    assertThat(vetos.motivo(ParDeContas.de(contaAna.id(), contaBruno.id())))
        .contains(MotivoVeto.BLOQUEIO);

    EncontrarPagina filaAna = EncontrarPagina.de(terracoAna).abrir(raiz());
    filaAna.entrarNaFilaPublica();
    EncontrarPagina filaBruno = EncontrarPagina.de(terracoBruno).abrir(raiz());
    filaBruno.entrarNaFilaPublica();

    terracoAna.page().waitForTimeout(2_500);
    assertThat(filaAna.estado()).hasText(FilaPublicaIT.TEXTO_VAZIO);
    assertThat(filaBruno.estado()).hasText(FilaPublicaIT.TEXTO_VAZIO);
  }

  private ContaDeTeste criarConta(String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    criadas.add(conta.id());
    return conta;
  }

  private TerracoPagina comConta(Participantes participantes, ContaDeTeste conta) {
    TerracoPagina pagina = Contas.comConta(participantes.novo(), conta, raiz());
    paginas.put(pagina, new EncontroDaContaPagina(pagina));
    return pagina;
  }
}
