package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conta.AoBanirConta;
import bipotheking.net.duora.conta.ContaId;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Desfaz todas as conexões ativas da conta banida na mesma transação do banimento, mantendo a ordem
 * global de travas antes da drenagem de cortes de voz ({@code @Order(-690)}).
 */
@Component
@Order(-700)
class ConexoesAoBanir implements AoBanirConta {

  private final RepositorioDeConexoes conexoes;
  private final Clock relogio;
  private final ApplicationEventPublisher eventos;

  ConexoesAoBanir(
      RepositorioDeConexoes conexoes, Clock relogio, ApplicationEventPublisher eventos) {
    this.conexoes = Objects.requireNonNull(conexoes);
    this.relogio = Objects.requireNonNull(relogio);
    this.eventos = Objects.requireNonNull(eventos);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void aoBanir(ContaId conta) {
    conexoes.travarTodasDaConta(conta);
    List<Conexao> ativas = conexoes.ativasDaContaParaAtualizar(conta);
    Instant agora = relogio.instant();
    int revogadas = conexoes.desfazerTodasDaConta(conta, agora);
    if (revogadas != ativas.size()) {
      throw new IllegalStateException("Revogação da conta divergiu das conexões travadas");
    }
    ativas.forEach(
        conexao -> eventos.publishEvent(new ConexaoDesfeita(conexao.id(), conexao.par(), agora)));
  }
}
