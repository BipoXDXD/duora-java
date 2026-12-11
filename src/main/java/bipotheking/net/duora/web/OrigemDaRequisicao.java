package bipotheking.net.duora.web;

import bipotheking.net.duora.nucleo.Origem;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lê a origem da conexão. O IP vem de {@code remoteAddr} e nunca dos cabeçalhos: {@code
 * X-Forwarded-For} e {@code CF-Connecting-IP} são forjáveis por qualquer cliente. Em produção, quem
 * troca o {@code remoteAddr} pelo IP do visitante é o Tomcat ({@code server.tomcat.remoteip.*}), e
 * só quando a conexão vem de um proxy em rede privada.
 *
 * <p>A porta vem de {@code remotePort}, a não ser que {@code duora.origem.cabecalho-da-porta} diga
 * em qual cabeçalho o proxy a informa. Com ele configurado, {@code remotePort} é a porta do proxy:
 * sem um valor válido no cabeçalho, a porta fica {@link #PORTA_DESCONHECIDA}.
 *
 * <p>O zone id de um IPv6 ({@code fe80::1%en0}) sai: o {@code inet} do Postgres não o aceita, e ele
 * só diz por qual interface local a conexão chegou.
 */
@Component
public class OrigemDaRequisicao {

  static final int PORTA_DESCONHECIDA = 0;
  private static final int MAIOR_PORTA = 65_535;

  private final String cabecalhoDaPorta;

  OrigemDaRequisicao(@Value("${duora.origem.cabecalho-da-porta:}") String cabecalhoDaPorta) {
    this.cabecalhoDaPorta = cabecalhoDaPorta;
  }

  public Origem de(HttpServletRequest request) {
    return new Origem(semZoneId(request.getRemoteAddr()), porta(request));
  }

  private int porta(HttpServletRequest request) {
    return cabecalhoDaPorta.isEmpty()
        ? request.getRemotePort()
        : portaInformada(request.getHeader(cabecalhoDaPorta));
  }

  private static int portaInformada(@Nullable String valor) {
    if (valor == null) {
      return PORTA_DESCONHECIDA;
    }
    try {
      int porta = Integer.parseInt(valor);
      return porta > 0 && porta <= MAIOR_PORTA ? porta : PORTA_DESCONHECIDA;
    } catch (NumberFormatException _) {
      return PORTA_DESCONHECIDA;
    }
  }

  private static String semZoneId(String ip) {
    int zona = ip.indexOf('%');
    return zona < 0 ? ip : ip.substring(0, zona);
  }
}
