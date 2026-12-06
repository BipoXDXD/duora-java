package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conexao.dominio.RepositorioDeDecisoes;
import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Desfaz todas as conexões ativas e remove decisões da conta excluída na mesma transação. */
@Component
@Order(-700)
class ConexaoAoExcluirConta implements AoExcluirConta {

  private final RepositorioDeConexoes conexoes;
  private final RepositorioDeDecisoes decisoes;
  private final Clock relogio;
  private final ApplicationEventPublisher eventos;

  ConexaoAoExcluirConta(
      RepositorioDeConexoes conexoes,
      RepositorioDeDecisoes decisoes,
      Clock relogio,
      ApplicationEventPublisher eventos) {
    this.conexoes = conexoes;
    this.decisoes = decisoes;
    this.relogio = relogio;
    this.eventos = eventos;
  }

  @Override
  public void excluir(ContaId conta) {
    // A coleta não adquire A: também as fontes já desfeitas precisam de C antes dos eventos/D.
    conexoes.travarTodasDaConta(conta);
    List<Conexao> ativas = conexoes.ativasDaContaParaAtualizar(conta);
    Instant agora = relogio.instant();
    int revogadas = conexoes.desfazerTodasDaConta(conta, agora);
    if (revogadas != ativas.size()) {
      throw new IllegalStateException("Revogação da conta divergiu das conexões travadas");
    }
    ativas.forEach(
        conexao -> eventos.publishEvent(new ConexaoDesfeita(conexao.id(), conexao.par(), agora)));
    decisoes.apagarDaConta(conta);
  }
}
