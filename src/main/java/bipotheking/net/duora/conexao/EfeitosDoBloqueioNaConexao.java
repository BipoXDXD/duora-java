package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.moderacao.BloqueioRegistrado;
import bipotheking.net.duora.moderacao.GuardasDaModeracao;
import bipotheking.net.duora.pareamento.ParDeContas;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** C é travada antes do bloqueio/veto; a revogação participa da mesma transação. */
@Component
class EfeitosDoBloqueioNaConexao implements GuardasDaModeracao {

  private final RepositorioDeConexoes repositorio;
  private final ObjectProvider<Conexoes> conexoes;

  EfeitosDoBloqueioNaConexao(RepositorioDeConexoes repositorio, ObjectProvider<Conexoes> conexoes) {
    this.repositorio = repositorio;
    this.conexoes = conexoes;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void travarPar(ParDeContas par) {
    repositorio.ativaEntreParaAtualizar(par);
  }

  @EventListener
  @Order(0)
  @Transactional(propagation = Propagation.MANDATORY)
  public void aoBloquear(BloqueioRegistrado evento) {
    repositorio
        .ativaEntreParaAtualizar(ParDeContas.de(evento.quem(), evento.alvo()))
        .ifPresent(
            conexao -> conexoes.getObject().desfazerNaTransacao(conexao.id(), evento.quem()));
  }
}
