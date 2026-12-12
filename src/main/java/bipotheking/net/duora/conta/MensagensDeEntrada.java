package bipotheking.net.duora.conta;

import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.nucleo.TextoPorIdioma;
import org.springframework.stereotype.Component;

/**
 * Os e-mails do pedido de entrada, no idioma do pedido: o link mágico e o aviso para e-mail
 * bloqueado. O token vai no fragmento ({@code #t=}), que o navegador não manda ao servidor nem a
 * quem pré-carrega o link.
 */
@Component
class MensagensDeEntrada {

  private static final String CAMINHO_DO_LINK = "/entrar/confirmar#t=";
  private static final TextoPorIdioma ASSUNTO_DO_LINK =
      new TextoPorIdioma("Seu link para entrar no Duora", "Your link to sign in to Duora");
  private static final TextoPorIdioma ABERTURA_DO_LINK =
      new TextoPorIdioma(
          "Olá! Use este link para entrar no Duora. Ele vale por 15 minutos e só funciona uma vez:",
          "Use this link to sign in to Duora. It works once and expires in 15 minutes:");
  private static final TextoPorIdioma FECHO_DO_LINK =
      new TextoPorIdioma(
          "Se você não pediu, ignore este e-mail.",
          "If you didn't ask for this, ignore this email.");
  private static final TextoPorIdioma ASSUNTO_DO_AVISO =
      new TextoPorIdioma("Cadastro no Duora", "Signing up for Duora");
  private static final TextoPorIdioma TEXTO_DO_AVISO =
      new TextoPorIdioma(
          "Não foi possível criar uma conta no Duora com este e-mail.",
          "We couldn't create a Duora account with this email.");
  private static final TextoPorIdioma TEXTO_CADASTRO_FECHADO =
      new TextoPorIdioma(
          "O cadastro do Duora ainda não abriu. Quando abrir, você poderá entrar com este e-mail.",
          "Duora isn't open for sign-ups yet. Once it opens, you can sign in with this email.");

  private final SitePublico site;

  MensagensDeEntrada(SitePublico site) {
    this.site = site;
  }

  /** O token é base64url e o endereço do site não tem consulta: o link dispensa escape no HTML. */
  MensagemDeEmail link(Email para, String token, Idioma idioma) {
    String link = site.endereco(CAMINHO_DO_LINK + token);
    String abertura = ABERTURA_DO_LINK.em(idioma);
    String fecho = FECHO_DO_LINK.em(idioma);
    String texto = abertura + "\n\n" + link + "\n\n" + fecho;
    String html =
        "<p>"
            + abertura
            + "</p>\n<p><a href=\""
            + link
            + "\">"
            + link
            + "</a></p>\n<p>"
            + fecho
            + "</p>";
    return new MensagemDeEmail(para.valor(), ASSUNTO_DO_LINK.em(idioma), texto, html);
  }

  MensagemDeEmail avisoDeBloqueio(Email para, Idioma idioma) {
    return aviso(para, TEXTO_DO_AVISO.em(idioma), idioma);
  }

  MensagemDeEmail avisoDeCadastroFechado(Email para, Idioma idioma) {
    return aviso(para, TEXTO_CADASTRO_FECHADO.em(idioma), idioma);
  }

  private static MensagemDeEmail aviso(Email para, String texto, Idioma idioma) {
    return new MensagemDeEmail(
        para.valor(), ASSUNTO_DO_AVISO.em(idioma), texto, "<p>" + texto + "</p>");
  }
}
