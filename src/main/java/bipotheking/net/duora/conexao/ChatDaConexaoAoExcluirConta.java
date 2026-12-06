package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.LimpezaDeConversa;
import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Apaga texto do autor depois de revogar e travar suas conexões; o CAS final continua na conta. */
@Component
@Order(-650)
class ChatDaConexaoAoExcluirConta implements AoExcluirConta {

  private final LimpezaDeConversa limpeza;

  ChatDaConexaoAoExcluirConta(LimpezaDeConversa limpeza) {
    this.limpeza = limpeza;
  }

  @Override
  public void excluir(ContaId conta) {
    limpeza.apagarDaConta(conta);
  }
}
