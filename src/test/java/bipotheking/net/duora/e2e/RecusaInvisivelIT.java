package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * Garante de ponta a ponta (Foco 1) que a recusa na decisão jamais aparece na tela nem nos payloads
 * de rede para quem disse sim.
 */
@Import(EncontrosDeTeste.class)
class RecusaInvisivelIT extends ContaE2eBase {

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private EncontrosDeTeste encontros;
  @Autowired private Conexoes conexoes;
  @Autowired private VetosDePar vetos;

  private final Map<TerracoPagina, EncontroDaContaPagina> paginas = new LinkedHashMap<>();

  @AfterEach
  void limpar() throws Throwable {
    LimpezaDeJornada.executar(EncontroDaContaPagina.limpezas(paginas.values(), raiz()));
  }

  @Test
  void quemDisseSimNaoRecebeSinalNemTextoQuandoOutroRecusa(Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    encontros.parear(contaAna, contaBruno);
    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);

    List<String> corposDecisaoAna = new CopyOnWriteArrayList<>();
    terracoAna
        .page()
        .onResponse(resposta -> {
          if (resposta.status() == 200
              && resposta.url().contains("/api/encontros/")
              && resposta.url().endsWith("/decisao")) {
            corposDecisaoAna.add(resposta.text());
          }
        });

    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.pedirParaEncerrar();
    bruno.aceitarEncerramento();
    assertThat(ana.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(bruno.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));

    ana.votarSim();
    assertThat(ana.respostaRegistrada("Bruno")).isVisible();

    bruno.votarNao();
    assertThat(bruno.respostaRegistrada("Ana")).isVisible();

    ana.page().reload();
    assertThat(ana.respostaRegistrada("Bruno")).isVisible();
    assertThat(ana.tituloConectaram()).hasCount(0);
    assertThat(ana.page().locator("body")).not().containsText("recus");
    assertThat(corposDecisaoAna).isNotEmpty();
    assertThat(corposDecisaoAna)
        .allSatisfy(corpo -> assertThat(corpo).doesNotContain("NAO").doesNotContain("recus"));

    assertThat(conexoes.ativaEntre(contaAna.id(), contaBruno.id())).isEmpty();
    assertThat(vetos.motivo(ParDeContas.de(contaAna.id(), contaBruno.id())))
        .contains(MotivoVeto.NAO);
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
