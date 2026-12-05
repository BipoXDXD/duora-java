package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.UUID;

/** Persistência do marco individual, sem recibo para o outro participante. */
public interface RepositorioDeLeiturasDaConexao {

  /**
   * Avança atomicamente o marco depois das guardas A/C e da autorização da sessão atual.
   *
   * @return {@code true} somente se inseriu ou avançou; {@code false} somente se a sequência
   *     pertence à conversa autorizada e já foi alcançada
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio com {@code MENSAGEM_INVALIDA} para sequência
   *     não positiva, ausente ou alheia à conversa/participação atual
   */
  boolean avancar(UUID conexaoId, ContaId conta, long ate, Instant agora);

  /** Remove todos os marcos individuais de leitura pertencentes à conta excluída. */
  int excluirDaConta(ContaId conta);
}
