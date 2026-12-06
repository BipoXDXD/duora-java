package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeLeiturasDaConexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDePreferenciasDeConversa;
import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Limpa preferências e marcos de leitura após guardas/revogações, antes do chat e do CAS final. */
@Component
@Order(-680)
class MetadadosDeConversaAoExcluirConta implements AoExcluirConta {

  private final RepositorioDePreferenciasDeConversa preferencias;
  private final RepositorioDeLeiturasDaConexao leituras;
  private final CoordenacaoDeAvisos avisos;

  MetadadosDeConversaAoExcluirConta(
      RepositorioDePreferenciasDeConversa preferencias,
      RepositorioDeLeiturasDaConexao leituras,
      CoordenacaoDeAvisos avisos) {
    this.preferencias = preferencias;
    this.leituras = leituras;
    this.avisos = avisos;
  }

  @Override
  public void excluir(ContaId conta) {
    avisos.excluirDaConta(conta.valor());
    preferencias.excluirDaConta(conta);
    leituras.excluirDaConta(conta);
  }
}
