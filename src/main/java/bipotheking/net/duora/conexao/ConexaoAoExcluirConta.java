package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conexao.dominio.RepositorioDeDecisoes;
import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import java.time.Clock;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Desfaz todas as conexões ativas e remove decisões da conta excluída na mesma transação. */
@Component
@Order(-700)
class ConexaoAoExcluirConta implements AoExcluirConta {

  private final RepositorioDeConexoes conexoes;
  private final RepositorioDeDecisoes decisoes;
  private final Clock relogio;

  ConexaoAoExcluirConta(
      RepositorioDeConexoes conexoes, RepositorioDeDecisoes decisoes, Clock relogio) {
    this.conexoes = conexoes;
    this.decisoes = decisoes;
    this.relogio = relogio;
  }

  @Override
  public void excluir(ContaId conta) {
    conexoes.desfazerTodasDaConta(conta, relogio.instant());
    decisoes.apagarDaConta(conta);
  }
}
