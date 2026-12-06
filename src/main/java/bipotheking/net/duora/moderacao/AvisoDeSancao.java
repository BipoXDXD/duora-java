package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.RepositorioDeRecursos;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.nucleo.Resumos;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Ouve o banimento formal na mesma transação, cria o registro único de recurso (30 dias) e
 * enfileira o e-mail com o motivo neutro da regra e o link de revisão ({@code #t=...}), nunca
 * expondo nota interna administrativa.
 */
@Component
class AvisoDeSancao {

  static final Duration VALIDADE_DO_TOKEN = Duration.ofDays(30);
  static final String ASSUNTO = "Duora: sua conta foi encerrada";
  private static final int BYTES_DO_TOKEN = 32;
  private static final Base64.Encoder BASE64URL = Base64.getUrlEncoder().withoutPadding();

  private final RepositorioDeRecursos recursos;
  private final Outbox outbox;
  private final GeradorDeIds geradorDeIds;
  private final RandomGenerator aleatorio;
  private final String urlPublica;

  AvisoDeSancao(
      RepositorioDeRecursos recursos,
      Outbox outbox,
      GeradorDeIds geradorDeIds,
      RandomGenerator aleatorio,
      @Value("${duora.url-publica}") String urlPublica) {
    this.recursos = Objects.requireNonNull(recursos, "recursos");
    this.outbox = Objects.requireNonNull(outbox, "outbox");
    this.geradorDeIds = Objects.requireNonNull(geradorDeIds, "geradorDeIds");
    this.aleatorio = Objects.requireNonNull(aleatorio, "aleatorio");
    Objects.requireNonNull(urlPublica, "urlPublica");
    this.urlPublica =
        urlPublica.endsWith("/") ? urlPublica.substring(0, urlPublica.length() - 1) : urlPublica;
  }

  @EventListener
  void aoBanir(BanimentoRegistrado evento) {
    Objects.requireNonNull(evento, "evento");
    byte[] bytes = new byte[BYTES_DO_TOKEN];
    aleatorio.nextBytes(bytes);
    String token = BASE64URL.encodeToString(bytes);
    byte[] tokenHash = Resumos.sha256(token);
    Instant expiraEm = evento.em().plus(VALIDADE_DO_TOKEN);
    boolean inserido =
        recursos.inserirSeAusente(geradorDeIds.novo(), evento.conta(), tokenHash, expiraEm);
    if (!inserido) {
      return;
    }
    String regra = TextosDeMotivo.daRegra(evento.motivo(), evento.motivoDenuncia().orElse(null));
    String link = urlPublica + "/recurso#t=" + token;
    recursos
        .emailDaConta(evento.conta())
        .ifPresent(email ->
            outbox.registrar(
                Outbox.EMAIL, "recurso:" + evento.conta().valor(), mensagem(email, regra, link)));
  }

  private static MensagemDeEmail mensagem(String para, String regra, String link) {
    String texto =
        "Sua conta no Duora foi encerrada. Motivo: "
            + regra
            + "\n\nSe achar que foi um engano, você pode pedir uma revisão, uma vez, por este link"
            + " (vale 30 dias):\n\n"
            + link;
    String html =
        "<p>Sua conta no Duora foi encerrada. Motivo: "
            + regra
            + "</p>\n<p>Se achar que foi um engano, você pode pedir uma revisão, uma vez, por este"
            + " link (vale 30 dias):</p>\n<p><a href=\""
            + link
            + "\">"
            + link
            + "</a></p>";
    return new MensagemDeEmail(para, ASSUNTO, texto, html);
  }
}
