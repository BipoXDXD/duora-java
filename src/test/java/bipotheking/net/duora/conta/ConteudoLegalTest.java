package bipotheking.net.duora.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

/** Conteúdo obrigatório dos textos publicados, sobre os arquivos reais de {@code legal/}. */
class ConteudoLegalTest {

  private static final String CONTATO = "support@meetduora.com";
  private static final String EMAIL_DO_ENCARREGADO = "encarregado@exemplo.invalid";
  private static final String NOME_DO_ENCARREGADO = "Pessoa Encarregada de Teste";

  private static final DocumentosLegais DOCUMENTOS =
      new DocumentosLegais(
          new DefaultResourceLoader(),
          "classpath:legal/",
          CONTATO,
          new EncarregadoDeDados(NOME_DO_ENCARREGADO, EMAIL_DO_ENCARREGADO));

  private static String texto(DocumentoLegal documento) {
    return DOCUMENTOS.html(documento).replaceAll("<[^>]+>", " ");
  }

  private static int palavras(DocumentoLegal documento) {
    return texto(documento).trim().split("\\s+").length;
  }

  @Test
  void termosTrazemOObrigatorio() {
    assertThat(DOCUMENTOS.atual(DocumentoLegal.TERMOS).versao()).isEqualTo("2026-12-06");
    assertThat(texto(DocumentoLegal.TERMOS))
        .contains(
            "18 anos",
            "verificação de idade",
            "nudez",
            "violência explícita",
            "Remoção após notificação",
            "conteúdo íntimo divulgado sem consentimento",
            "recurso",
            "60 segundos",
            "abuso infantil",
            CONTATO);
  }

  @Test
  void termosComAte800Palavras() {
    assertThat(palavras(DocumentoLegal.TERMOS)).isLessThanOrEqualTo(800);
  }

  @Test
  void privacidadeTrazOObrigatorio() {
    assertThat(DOCUMENTOS.atual(DocumentoLegal.PRIVACIDADE).versao()).isEqualTo("2026-12-12");
    assertThat(texto(DocumentoLegal.PRIVACIDADE))
        .contains(
            "cerca de 5 km",
            "30 dias após o fim do encontro",
            "Backblaze",
            "Cópias de segurança",
            "cerca de 30 dias",
            "cerca de 6 meses",
            "a outra pessoa não vê seu IP",
            "sem gravar",
            "Resend",
            "Cloudflare",
            "proxy",
            "Cloudflare Turnstile",
            "Excluir conta",
            "selfie",
            "Amazon Web Services",
            "Estados Unidos",
            "RG ou da CNH",
            "frente e do verso do RG ou da CNH e uma selfie nova, que vão juntas para a Amazon"
                + " Web Services",
            "sem guardar as imagens",
            "Registramos a versão do consentimento que você aceitou e quando.",
            "6 meses",
            "Clipe de voz de denúncia",
            "Comentário do feedback pós-encontro",
            "90 dias",
            "Evidência de denúncia",
            "30 dias depois de resolvida a denúncia",
            "3 dias úteis",
            "ANPD",
            "abuso infantil",
            "encarregado",
            NOME_DO_ENCARREGADO,
            EMAIL_DO_ENCARREGADO);
    assertThat(texto(DocumentoLegal.PRIVACIDADE)).doesNotContainIgnoringCase("sightengine");
  }

  @Test
  void segurancaTrazOObrigatorioEAte700Palavras() {
    assertThat(DOCUMENTOS.atual(DocumentoLegal.SEGURANCA).versao()).isEqualTo("2026-12-06");
    assertThat(texto(DocumentoLegal.SEGURANCA))
        .contains(
            "Ligue 180",
            "Disque 100",
            "190",
            "SaferNet Brasil",
            "Denúncia Online",
            "2026-12-06",
            "P0",
            "12 h",
            "P1",
            "24 h",
            "P2",
            "48 h",
            "/denunciar",
            "recurso",
            "PIX");
    assertThat(DOCUMENTOS.html(DocumentoLegal.SEGURANCA))
        .contains(
            "https://new.safernet.org.br/denuncie",
            "https://servicos.dpf.gov.br/ferramentas/mobile/denuncia.html");
    assertThat(palavras(DocumentoLegal.SEGURANCA)).isLessThanOrEqualTo(700);
  }

  /** A fila e o pareamento (Etapa 4) estão em "O que tratamos", sem cópia dos dados na fila. */
  @Test
  void privacidadeTrazAFilaEOPareamento() {
    assertThat(texto(DocumentoLegal.PRIVACIDADE))
        .contains(
            "Fila e pareamento:",
            "usamos idade, intenções, ajustes de busca, dados de namoro (com seu consentimento) e"
                + " a área de cerca de 5 km para achar alguém compatível. Nada disso é copiado para"
                + " a fila.");
  }

  /**
   * O Cloudflare só varre o que passa pelo cache dele, e as fotos saem {@code private}: a política
   * não pode prometer essa varredura. A análise automática das fotos também não reconhece abuso
   * infantil; quem identifica é gente.
   */
  @Test
  void privacidadeNaoPrometeVarreduraDeAbusoInfantilNoCloudflare() {
    assertThat(texto(DocumentoLegal.PRIVACIDADE))
        .contains("identificado por denúncia ou pela revisão humana")
        .doesNotContainIgnoringCase("csam")
        .doesNotContainIgnoringCase("varredura");
  }

  /** A conferência do documento saiu da Didit (ADR 0007): a política não pode citá-la. */
  @Test
  void privacidadeNaoCitaADidit() {
    assertThat(texto(DocumentoLegal.PRIVACIDADE)).doesNotContainIgnoringCase("didit");
  }

  @Test
  void controladorLiteralENomeDoEncarregadoSoNoPapelDeEncarregado() {
    String privacidade = texto(DocumentoLegal.PRIVACIDADE);

    assertThat(privacidade)
        .contains("O controlador dos dados é o responsável pelo Duora.")
        .containsOnlyOnce(NOME_DO_ENCARREGADO)
        .contains("O encarregado pelo tratamento de dados pessoais é " + NOME_DO_ENCARREGADO + ".");
  }

  @Test
  void contatosViramLinksDeEmail() {
    assertThat(DOCUMENTOS.html(DocumentoLegal.TERMOS)).contains(mailto(CONTATO));
    assertThat(DOCUMENTOS.html(DocumentoLegal.PRIVACIDADE))
        .contains(mailto(CONTATO), mailto(EMAIL_DO_ENCARREGADO));
  }

  private static String mailto(String email) {
    return "href=\"mailto:" + email + "\"";
  }

  @Test
  void privacidadeComAte1300Palavras() {
    assertThat(palavras(DocumentoLegal.PRIVACIDADE)).isLessThanOrEqualTo(1300);
  }

  @Test
  void nenhumFalaEmSenhaNemSobraMarcador() {
    for (DocumentoLegal documento : DocumentoLegal.values()) {
      assertThat(texto(documento)).as(documento.caminho()).doesNotContain("senha", "{{");
    }
  }
}
