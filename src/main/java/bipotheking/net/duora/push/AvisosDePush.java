package bipotheking.net.duora.push;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.push.dominio.RepositorioDeInscricoes;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Põe na outbox um aviso de push para cada navegador inscrito da conta, na transação de quem avisa:
 * um rollback não deixa mensagem nem marca de aviso. A entrega fica com o processador da outbox.
 */
@Service
public class AvisosDePush {

  private final RepositorioDeInscricoes repositorio;
  private final Outbox outbox;
  private final Clock relogio;

  AvisosDePush(RepositorioDeInscricoes repositorio, Outbox outbox, Clock relogio) {
    this.repositorio = repositorio;
    this.outbox = outbox;
    this.relogio = relogio;
  }

  /**
   * Uma mensagem por inscrição da conta e {@code ultimo_aviso_em} em todas. Sem inscrição, nada.
   *
   * @throws org.springframework.transaction.IllegalTransactionStateException sem transação aberta
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void registrar(ContaId conta, TipoDePush tipo) {
    Instant agora = relogio.instant();
    String titular = CargaDePush.titular(conta);
    for (InscricaoDePush inscricao : repositorio.daConta(conta)) {
      outbox.registrar(
          CargaDePush.TIPO_NA_OUTBOX,
          titular,
          new CargaDePush(inscricao.id(), tipo.valor(), agora));
    }
    repositorio.marcarAviso(conta, agora);
  }
}
