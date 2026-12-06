package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;

/** Limpeza de mensagens pelo dono da conversa, independente da evidência de moderação. */
public interface LimpezaDeConversa {

  /** Na transação de exclusão, depois que todas as conexões da conta já foram travadas. */
  int apagarDaConta(ContaId conta);

  /** Trava C em ordem antes de apagar até 1000 mensagens; referência estrita em desfeita_em. */
  int apagarExpiradas(Instant limite, int tamanhoDoLote);

  long contarExpiradas(Instant limite);
}
