package bipotheking.net.duora.conta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.nucleo.Idioma;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.util.FileSystemUtils;

class DocumentosLegaisTest {

  private static final String CONTATO = "teste@exemplo.com";
  private static final EncarregadoDeDados ENCARREGADO =
      new EncarregadoDeDados("Pessoa encarregada", "Person in charge", "dpo@exemplo.invalid");

  /** Calculado uma vez com {@code shasum -a 256} sobre o arquivo com os marcadores trocados. */
  private static final String RESUMO_DOS_TERMOS_VALIDOS =
      "f68937acb5e70d23070a2d939655d7cd2bc8b842ec6378b284cbe8e85e875d1a";

  private static DocumentosLegais de(String cenario) {
    return em("classpath:legal-teste/" + cenario + "/");
  }

  private static DocumentosLegais em(String diretorio) {
    return new DocumentosLegais(new DefaultResourceLoader(), diretorio, CONTATO, ENCARREGADO);
  }

  @Test
  void leVersaoEResumo() {
    VersaoDeDocumento versao = de("valido").atual(DocumentoLegal.TERMOS, Idioma.PT);

    assertThat(versao).isEqualTo(new VersaoDeDocumento("2026-01-02", RESUMO_DOS_TERMOS_VALIDOS));
  }

  @Test
  void trocaMarcadoresDeContatoEEncarregado() {
    String html = de("valido").html(DocumentoLegal.TERMOS, Idioma.PT);

    assertThat(html)
        .contains(CONTATO, "Pessoa encarregada", "dpo@exemplo.invalid")
        .doesNotContain("{{");
  }

  @Test
  void autolinkDeEmailViraMailtoMesmoComHtmlEscapado() {
    String html = de("valido").html(DocumentoLegal.TERMOS, Idioma.PT);

    assertThat(html).contains("href=\"mailto:teste@exemplo.com\">teste@exemplo.com</a>");
  }

  @Test
  void htmlSemOFrontMatter() {
    String html = de("valido").html(DocumentoLegal.TERMOS, Idioma.PT);

    assertThat(html).startsWith("<h1>Termos de uso</h1>").doesNotContain("versao");
  }

  @Test
  void htmlBrutoEscapado() {
    String html = de("com-html").html(DocumentoLegal.TERMOS, Idioma.PT);

    assertThat(html).contains("&lt;script&gt;").doesNotContain("<script>");
  }

  @Test
  void linkJavascriptSaneado() {
    String html = de("com-html").html(DocumentoLegal.TERMOS, Idioma.PT);

    assertThat(html).doesNotContain("href=\"javascript:");
  }

  @Test
  void semFrontMatterFalha() {
    assertThatThrownBy(() -> de("sem-front-matter"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("sem-front-matter/termos.md");
  }

  @Test
  void versaoMalFormadaFalha() {
    assertThatThrownBy(() -> de("versao-invalida"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("versao-invalida/termos.md");
  }

  @Test
  void marcadorDesconhecidoFalha() {
    assertThatThrownBy(() -> de("marcador-desconhecido"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("marcador-desconhecido/termos.md")
        .hasMessageContaining("{{encarregado.nome}}");
  }

  @Test
  void arquivoAusenteFalha() {
    assertThatThrownBy(() -> de("sem-privacidade"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("sem-privacidade/privacidade.md");
  }

  @Test
  void leCentralDeSegurancaSemExigirAceite() {
    DocumentosLegais documentos = de("valido");

    assertThat(documentos.atual(DocumentoLegal.SEGURANCA, Idioma.PT).versao())
        .isEqualTo("2026-01-02");
    assertThat(documentos.html(DocumentoLegal.SEGURANCA, Idioma.PT))
        .startsWith("<h1>Central de segurança</h1>")
        .contains("href=\"mailto:teste@exemplo.com\">teste@exemplo.com</a>");
    assertThat(DocumentoLegal.SEGURANCA.exigeAceite()).isFalse();
    assertThat(DocumentoLegal.aceitaveis())
        .containsExactly(
            DocumentoLegal.TERMOS, DocumentoLegal.PRIVACIDADE, DocumentoLegal.BIOMETRIA);
  }

  @Test
  void textoEmInglesTemAMesmaVersaoEResumoProprio() {
    DocumentosLegais documentos = de("valido");

    VersaoDeDocumento portugues = documentos.atual(DocumentoLegal.TERMOS, Idioma.PT);
    VersaoDeDocumento ingles = documentos.atual(DocumentoLegal.TERMOS, Idioma.EN);

    assertThat(ingles.versao()).isEqualTo(portugues.versao());
    assertThat(ingles.resumoSha256()).isNotEqualTo(portugues.resumoSha256());
    assertThat(documentos.html(DocumentoLegal.TERMOS, Idioma.EN))
        .startsWith("<h1>Terms of Use</h1>")
        .contains(CONTATO, "Person in charge", "dpo@exemplo.invalid")
        .doesNotContain("Pessoa encarregada", "{{");
  }

  @Test
  void semOTextoEmInglesFalha(@TempDir Path raiz) throws IOException {
    copiarValido(raiz);
    Files.delete(raiz.resolve("en/privacidade.md"));

    assertThatThrownBy(() -> em(raiz.toUri().toString()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("ausente")
        .hasMessageContaining("en/privacidade.md");
  }

  @Test
  void inglesComOutraVersaoFalha(@TempDir Path raiz) throws IOException {
    copiarValido(raiz);
    trocarNosTermosEmIngles(raiz, "2026-01-02", "2026-01-03");

    assertThatThrownBy(() -> em(raiz.toUri().toString()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("en/termos.md")
        .hasMessageContaining("2026-01-02")
        .hasMessageContaining("2026-01-03");
  }

  @Test
  void marcadorDesconhecidoEmInglesFalha(@TempDir Path raiz) throws IOException {
    copiarValido(raiz);
    trocarNosTermosEmIngles(raiz, "{{contato}}", "{{contact}}");

    assertThatThrownBy(() -> em(raiz.toUri().toString()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("en/termos.md")
        .hasMessageContaining("{{contact}}");
  }

  private static void copiarValido(Path destino) throws IOException {
    Path origem = new ClassPathResource("legal-teste/valido").getFile().toPath();
    FileSystemUtils.copyRecursively(origem, destino);
  }

  private static void trocarNosTermosEmIngles(Path raiz, String de, String para)
      throws IOException {
    Path termos = raiz.resolve("en/termos.md");
    Files.writeString(termos, Files.readString(termos).replace(de, para));
  }
}
