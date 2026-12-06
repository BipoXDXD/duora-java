package bipotheking.net.duora.eventos;

import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Inicia a coleta depois da guarda F, antes de sala/encontro/conexão emitirem qualquer aviso. */
@Component
@Order(-2000)
class ReuneEventosAoExcluirConta implements AoExcluirConta {

  private final CanalDeEventos canal;

  ReuneEventosAoExcluirConta(CanalDeEventos canal) {
    this.canal = canal;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void excluir(ContaId conta) {
    canal.reunirNaExclusao(conta);
  }
}
