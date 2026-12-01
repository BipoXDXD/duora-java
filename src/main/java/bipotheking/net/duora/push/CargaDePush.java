package bipotheking.net.duora.push;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.UUID;

/**
 * A mensagem de push na outbox: só o id da inscrição, o tipo e quando o aviso nasceu. Sem texto nem
 * endpoint (H4): o processador lê a inscrição na hora de enviar, e a que sumiu não recebe nada.
 *
 * @param tipo o {@link TipoDePush#valor()}
 * @param criadoEm o aviso com mais de 1 hora já não vale e sai sem envio
 */
public record CargaDePush(UUID inscricaoId, String tipo, Instant criadoEm) {

  /** O tipo das mensagens de push na {@link bipotheking.net.duora.notificacao.Outbox}. */
  public static final String TIPO_NA_OUTBOX = "push";

  /** O titular dos avisos da conta na outbox, para a exclusão esquecê-los. */
  static String titular(ContaId conta) {
    return "push:" + conta;
  }
}
