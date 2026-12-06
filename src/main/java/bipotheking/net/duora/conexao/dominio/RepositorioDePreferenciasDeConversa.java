package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.UUID;

/** Escrita individual: cada operação conserva as demais preferências da conversa. */
public interface RepositorioDePreferenciasDeConversa {

  void ocultar(UUID conexaoId, ContaId conta, boolean oculta, Instant agora);

  void avisos(UUID conexaoId, ContaId conta, boolean ativos);

  /** Exclusão lógica da conta precisa apagar os metadados sem depender das FKs. */
  int excluirDaConta(ContaId conta);
}
