package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.notificacao.EnvioDeEmail;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.ProcessadorDeOutbox;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Entrega o resumo numérico de alertas de SLA da fila aos e-mails administrativos configurados, sem
 * incluir apelidos, identificadores ou endereços no texto da mensagem.
 */
@Component
public class EmailDeAlertaDaFila implements ProcessadorDeOutbox<EmailDeAlertaDaFila.Carga> {

  public static final String TIPO = "email-alerta-fila";
  static final String ASSUNTO = "Duora: denúncias aguardando análise";

  public record Carga(int urgentes, int vencidas) {}

  private final DestinatariosDeAlertaDeModeracao destinatarios;
  private final EnvioDeEmail envioDeEmail;
  private final String linkPainel;

  EmailDeAlertaDaFila(
      DestinatariosDeAlertaDeModeracao destinatarios,
      EnvioDeEmail envioDeEmail,
      @Value("${duora.url-publica}") String urlPublica) {
    this.destinatarios = Objects.requireNonNull(destinatarios, "destinatarios");
    this.envioDeEmail = Objects.requireNonNull(envioDeEmail, "envioDeEmail");
    Objects.requireNonNull(urlPublica, "urlPublica");
    if (urlPublica.isBlank()) {
      throw new IllegalArgumentException("duora.url-publica não pode ser vazio");
    }
    String base =
        urlPublica.endsWith("/") ? urlPublica.substring(0, urlPublica.length() - 1) : urlPublica;
    this.linkPainel = base + "/admin";
  }

  @Override
  public String tipo() {
    return TIPO;
  }

  @Override
  public Class<Carga> tipoDaCarga() {
    return Carga.class;
  }

  @Override
  public void processar(Carga carga, UUID idDaMensagem) {
    Objects.requireNonNull(carga, "carga");
    Objects.requireNonNull(idDaMensagem, "idDaMensagem");
    List<String> emails = destinatarios.emails();
    if (emails.isEmpty()) {
      return;
    }
    String texto =
        "Há "
            + carga.urgentes()
            + " itens urgentes e "
            + carga.vencidas()
            + " vencidos na fila. Abra "
            + linkPainel
            + " para analisar.";
    String html =
        "<p>Há "
            + carga.urgentes()
            + " itens urgentes e "
            + carga.vencidas()
            + " vencidos na fila.</p>\n<p><a href=\""
            + linkPainel
            + "\">"
            + linkPainel
            + "</a></p>";
    for (String email : emails) {
      UUID chave =
          UUID.nameUUIDFromBytes((idDaMensagem + ":" + email).getBytes(StandardCharsets.UTF_8));
      envioDeEmail.enviar(new MensagemDeEmail(email, ASSUNTO, texto, html), chave);
    }
  }
}
