package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import com.microsoft.playwright.options.AriaRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * O encontro privado por convite: o link leva as duas pessoas ao cenário escolhido, vale para uma
 * entrada só e, aberto sem sessão, fica guardado até a pessoa entrar na conta.
 */
class EncontroPrivadoIT extends ContaE2eBase {

  private static final String TERRACO = "Terraço das Estrelas Cadentes";

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  private final List<EncontroDaContaPagina> paginas = new ArrayList<>();

  @AfterEach
  void conferirTransporteDaConta() throws Throwable {
    LimpezaDeJornada.executar(EncontroDaContaPagina.limpezas(paginas, raiz()));
  }

  @Test
  void conviteLevaAoCenarioEscolhido(Participantes participantes) {
    TerracoPagina ana = comPerfil(participantes, "Ana");
    TerracoPagina bruno = comPerfil(participantes, "Bruno");

    String link = EncontrarPagina.de(ana).abrir(raiz()).criarConvite(TERRACO);
    EncontrarPagina.de(bruno).abrirConvite(link).entrarNoEncontro();

    assertNoTerracoCom(ana, "Bruno");
    assertNoTerracoCom(bruno, "Ana");
  }

  @Test
  void conviteUsadoNaoValeParaTerceiro(Participantes participantes) {
    TerracoPagina ana = comPerfil(participantes, "Ana");
    TerracoPagina bruno = comPerfil(participantes, "Bruno");
    TerracoPagina cris = comPerfil(participantes, "Cris");
    String link = EncontrarPagina.de(ana).abrir(raiz()).criarConvite(null);
    EncontrarPagina.de(bruno).abrirConvite(link).entrarNoEncontro();
    assertNoTerracoCom(bruno, "Ana");

    EncontrarPagina.de(cris).abrirConvite(link).entrarNoEncontro();

    assertThat(cris.page().getByRole(AriaRole.ALERT))
        .hasText("Este convite não vale mais. Peça um novo a quem chamou você.");
    assertThat(cris.page()).hasURL(raiz() + "convite");
  }

  @Test
  void convitePendenteValeDepoisDeEntrar(Participantes participantes) {
    TerracoPagina ana = comPerfil(participantes, "Ana");
    String link = EncontrarPagina.de(ana).abrir(raiz()).criarConvite(null);
    ContaDeTeste contaDoBruno = contaComPerfil("Bruno");
    TerracoPagina bruno = observar(participantes.novo());

    EncontrarPagina.de(bruno).abrirConvite(link);
    assertThat(bruno.page().getByText("Para entrar no encontro, entre na sua conta.")).isVisible();

    Contas.comConta(bruno, contaDoBruno, raiz());
    EncontrarPagina.de(bruno).abrirConvite(raiz() + "convite").entrarNoEncontro();

    assertNoTerracoCom(bruno, "Ana");
    assertNoTerracoCom(ana, "Bruno");
  }

  private void assertNoTerracoCom(TerracoPagina pessoa, String apelidoDoPar) {
    assertThat(pessoa.page()).hasURL(raiz() + "encontro");
    assertThat(pessoa.parceiro(apelidoDoPar)).isVisible();
  }

  private TerracoPagina comPerfil(Participantes participantes, String apelido) {
    return observar(Contas.comConta(participantes.novo(), contaComPerfil(apelido), raiz()));
  }

  private TerracoPagina observar(TerracoPagina pagina) {
    paginas.add(new EncontroDaContaPagina(pagina));
    return pagina;
  }

  private ContaDeTeste contaComPerfil(String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    return conta;
  }
}
