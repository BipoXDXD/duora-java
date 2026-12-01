package bipotheking.net.duora.push;

import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.push.dominio.RepositorioDeInscricoes;
import org.springframework.stereotype.Component;

/**
 * Apaga as inscrições de push da conta e esquece os avisos dela ainda na outbox, na transação da
 * exclusão. A conta fica como lápide (a linha não sai), então o {@code on delete cascade} da chave
 * estrangeira nunca dispara sozinho.
 */
@Component
class PushAoExcluirConta implements AoExcluirConta {

  private final RepositorioDeInscricoes repositorio;
  private final Outbox outbox;

  PushAoExcluirConta(RepositorioDeInscricoes repositorio, Outbox outbox) {
    this.repositorio = repositorio;
    this.outbox = outbox;
  }

  @Override
  public void excluir(ContaId conta) {
    repositorio.apagarDaConta(conta);
    outbox.esquecerTitular(CargaDePush.titular(conta));
  }
}
