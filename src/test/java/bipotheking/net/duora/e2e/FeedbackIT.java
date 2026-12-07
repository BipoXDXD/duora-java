package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * Jornada de feedback opcional pós-encontro na tela de decisão: exibe após a escolha de conexão,
 * envia resposta com comentário opcional (ocultando o formulário após envio/recarga) e permite
 * pular sem enviar.
 */
@Import(EncontrosDeTeste.class)
class FeedbackIT extends ContaE2eBase {

  private static final String PERGUNTA_FEEDBACK =
      "Você gostaria de fazer algo assim de novo com alguém?";
  private static final String CONFIRMACAO_FEEDBACK =
      "Recebemos sua resposta. Ela ajuda a melhorar o Duora.";

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private EncontrosDeTeste encontros;

  private final Map<TerracoPagina, EncontroDaContaPagina> paginas = new LinkedHashMap<>();

  @AfterEach
  void limpar() throws Throwable {
    LimpezaDeJornada.executar(EncontroDaContaPagina.limpezas(paginas.values(), raiz()));
  }

  @Test
  void participantesConcluemEncontroEEnviamOuPulamFeedback(Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    encontros.parear(contaAna, contaBruno);

    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);
    List<String> errosDePagina = new ArrayList<>();
    terracoAna.page().onPageError(erro -> errosDePagina.add("ana: " + erro));
    terracoBruno.page().onPageError(erro -> errosDePagina.add("bruno: " + erro));

    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.pedirParaEncerrar();
    bruno.aceitarEncerramento();
    assertThat(ana.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(bruno.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(ana.tituloDecisao()).isVisible();
    assertThat(bruno.tituloDecisao()).isVisible();

    assertThat(ana.page().getByText(PERGUNTA_FEEDBACK, new Page.GetByTextOptions().setExact(true)))
        .hasCount(0);

    ana.votarSim();
    assertThat(ana.respostaRegistrada("Bruno")).isVisible();
    assertThat(ana.page().getByText(PERGUNTA_FEEDBACK, new Page.GetByTextOptions().setExact(true)))
        .isVisible();

    ana.page()
        .getByRole(AriaRole.RADIO, new Page.GetByRoleOptions().setName("Sim").setExact(true))
        .check();
    ana.page()
        .getByLabel(Pattern.compile("^Quer contar mais\\?"))
        .fill("Conversa tranquila e respeitosa.");
    ana.cenario().botao("Enviar").click();
    assertThat(
            ana.page().getByText(CONFIRMACAO_FEEDBACK, new Page.GetByTextOptions().setExact(true)))
        .isVisible();

    ana.page().reload();
    assertThat(ana.respostaRegistrada("Bruno")).isVisible();
    assertThat(ana.page().getByText(PERGUNTA_FEEDBACK, new Page.GetByTextOptions().setExact(true)))
        .hasCount(0);
    assertThat(
            ana.page()
                .getByRole(
                    AriaRole.RADIO, new Page.GetByRoleOptions().setName("Sim").setExact(true)))
        .hasCount(0);

    bruno.votarNao();
    assertThat(bruno.respostaRegistrada("Ana")).isVisible();
    assertThat(
            bruno.page().getByText(PERGUNTA_FEEDBACK, new Page.GetByTextOptions().setExact(true)))
        .isVisible();
    bruno.cenario().botao("Pular").click();
    assertThat(
            bruno.page().getByText(PERGUNTA_FEEDBACK, new Page.GetByTextOptions().setExact(true)))
        .hasCount(0);

    assertThat(errosDePagina).isEmpty();
  }

  private ContaDeTeste criarConta(String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    return conta;
  }

  private TerracoPagina comConta(Participantes participantes, ContaDeTeste conta) {
    TerracoPagina pagina = Contas.comConta(participantes.novo(), conta, raiz());
    paginas.put(pagina, new EncontroDaContaPagina(pagina));
    return pagina;
  }
}
