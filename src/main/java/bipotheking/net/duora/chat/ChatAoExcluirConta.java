package bipotheking.net.duora.chat;

import bipotheking.net.duora.chat.dominio.RepositorioDeImagensDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeMensagensDoEncontro;
import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.web.ArmazemDeImagens;
import java.util.List;
import java.util.UUID;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Apaga mensagens, ocultações e imagens enviadas pela conta excluída e remove os arquivos no disco
 * somente após o commit da transação de exclusão.
 */
@Component
@Order(-800)
class ChatAoExcluirConta implements AoExcluirConta {

  private static final String CATEGORIA = "encontro";

  private final RepositorioDeMensagensDoEncontro mensagens;
  private final RepositorioDeImagensDoEncontro imagens;
  private final ArmazemDeImagens armazem;

  ChatAoExcluirConta(
      RepositorioDeMensagensDoEncontro mensagens,
      RepositorioDeImagensDoEncontro imagens,
      ArmazemDeImagens armazem) {
    this.mensagens = mensagens;
    this.imagens = imagens;
    this.armazem = armazem;
  }

  @Override
  public void excluir(ContaId conta) {
    imagens.apagarOcultasPorConta(conta);
    mensagens.apagarPorAutor(conta);
    List<UUID> imagemIds = imagens.apagarPorAutor(conta);
    if (imagemIds.isEmpty()) {
      return;
    }
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              apagarArquivos(imagemIds);
            }
          });
    } else {
      apagarArquivos(imagemIds);
    }
  }

  private void apagarArquivos(List<UUID> imagemIds) {
    for (UUID id : imagemIds) {
      armazem.apagar(CATEGORIA, id);
    }
  }
}
