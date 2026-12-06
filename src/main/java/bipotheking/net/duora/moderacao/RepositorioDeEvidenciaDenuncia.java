package bipotheking.net.duora.moderacao;

import java.time.Instant;
import java.util.UUID;

/** Persistência restrita da evidência unificada em {@code evidencia_denuncia}. */
public interface RepositorioDeEvidenciaDenuncia {

  /** Grava na mesma transação apenas se a denúncia ainda estiver pendente e sem evidência. */
  boolean guardarSePendenteEAusente(
      UUID denunciaId, ConteudoParaRevisao conteudo, Instant capturadaEm);

  /** Remove o {@code imagemId} do item cuja imagem original já não existe antes da cópia. */
  void marcarImagemIndisponivel(UUID denunciaId, UUID imagemId);
}
