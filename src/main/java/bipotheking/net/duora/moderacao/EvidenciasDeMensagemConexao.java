package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.UUID;

/** Evidência restrita na mesma transação da denúncia; não expõe consulta pública. */
public interface EvidenciasDeMensagemConexao {

  /** Depois de A/R, trava C e relê autoria/participação/prazo antes do insert da denúncia. */
  SnapshotDeMensagem preparar(ContaId denunciante, UUID mensagemId, Instant agora);

  /** Insere uma única vez, somente numa denúncia pendente, sem sobrescrever a cópia existente. */
  void vincular(UUID denunciaId, SnapshotDeMensagem snapshot);

  /** Implementada pelo dono da conversa, sem depender do adaptador ou serviço de evidência. */
  interface Fonte {
    SnapshotDeMensagem preparar(ContaId denunciante, UUID mensagemId, Instant agora);
  }
}
