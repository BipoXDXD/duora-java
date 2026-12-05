package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDePreferenciasDeConversa;
import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Limpa preferências após as guardas/revogações, antes do chat e do CAS final da conta. */
@Component
@Order(-680)
class MetadadosDeConversaAoExcluirConta implements AoExcluirConta {

  private final RepositorioDePreferenciasDeConversa preferencias;

  MetadadosDeConversaAoExcluirConta(RepositorioDePreferenciasDeConversa preferencias) {
    this.preferencias = preferencias;
  }

  @Override
  public void excluir(ContaId conta) {
    preferencias.excluirDaConta(conta);
  }
}
