package bipotheking.net.duora.piloto;

import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.piloto.dominio.RepositorioDeFeedback;
import java.util.Objects;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Remove os feedbacks vinculados à conta excluída dentro da transação de exclusão. */
@Component
@Order(-600)
class FeedbackAoExcluirConta implements AoExcluirConta {

  private final RepositorioDeFeedback repositorio;

  FeedbackAoExcluirConta(RepositorioDeFeedback repositorio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
  }

  @Override
  public void excluir(ContaId conta) {
    repositorio.apagarDaConta(Objects.requireNonNull(conta, "conta"));
  }
}
