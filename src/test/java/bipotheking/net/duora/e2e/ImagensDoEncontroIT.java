package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import com.microsoft.playwright.options.AriaRole;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * Fluxo completo de imagens no encontro: aceite explícito dos dois, chegada borrada com clique para
 * ver versão nítida sem EXIF, desligamento a qualquer hora e denúncia direta da imagem.
 */
@Import(EncontrosDeTeste.class)
class ImagensDoEncontroIT extends ContaE2eBase {

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private EncontrosDeTeste encontros;

  private final Map<TerracoPagina, EncontroDaContaPagina> paginas = new LinkedHashMap<>();

  @AfterEach
  void limpar() throws Throwable {
    LimpezaDeJornada.executar(EncontroDaContaPagina.limpezas(paginas.values(), raiz()));
  }

  @Test
  void imagensSoAbremComAceiteDosDoisChegamBorradasEPodemSerDesligadasOuDenunciadas(
      Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    encontros.parear(contaAna, contaBruno);
    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);

    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    assertThat(ana.botaoEnviarImagem()).hasCount(0);
    assertThat(bruno.botaoEnviarImagem()).hasCount(0);

    ana.permitirImagens();
    assertThat(ana.conversa())
        .containsText("Você permitiu imagens. Esperando a outra pessoa aceitar.");
    assertThat(ana.botaoEnviarImagem()).hasCount(0);

    bruno.permitirImagens();
    assertThat(ana.botaoEnviarImagem()).isVisible();
    assertThat(bruno.botaoEnviarImagem()).isVisible();

    ana.enviarImagem("retrato.jpg", "image/jpeg", FotosDeTeste.fixture(FotosDeTeste.RETRATO));
    assertThat(bruno.imagemBorrada()).isVisible();
    assertThat(bruno.imagemBorrada()).hasAttribute("src", Pattern.compile("/borrada$"));

    bruno.verImagem();
    assertThat(bruno.imagemNitida()).isVisible();
    assertThat(bruno.imagemNitida()).hasAttribute("src", Pattern.compile("/nitida$"));

    ana.desligarImagens();
    assertThat(ana.botaoEnviarImagem()).hasCount(0);
    assertThat(bruno.botaoEnviarImagem()).hasCount(0);

    bruno.denunciarImagem("Imagem sensível");
    assertThat(bruno.page()).hasURL(raiz() + "encontrar?aviso=denuncia");
    assertThat(bruno.page().getByRole(AriaRole.STATUS)).hasText("Denúncia enviada.");
    assertThat(ana.tituloDecisao()).isVisible();
    assertThat(ana.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(ana.page().locator("body")).not().containsText("denúnc");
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
