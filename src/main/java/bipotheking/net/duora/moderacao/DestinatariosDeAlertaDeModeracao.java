package bipotheking.net.duora.moderacao;

import java.util.List;

/** SPI para obter os endereços de e-mail autorizados a receber alertas de SLA da moderação. */
public interface DestinatariosDeAlertaDeModeracao {

  List<String> emails();
}
