package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeBanimentos;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Ao excluir uma conta, apaga apenas o texto livre ({@code detalhe}) das denúncias feitas por ela,
 * preservando denúncias contra ela e trilha de auditoria.
 */
@Component
class ModeracaoAoExcluirConta implements AoExcluirConta {

  private final RepositorioDeBanimentos repositorio;

  ModeracaoAoExcluirConta(RepositorioDeBanimentos repositorio) {
    this.repositorio = Objects.requireNonNull(repositorio);
  }

  @Override
  public void excluir(ContaId conta) {
    repositorio.apagarDetalhesDasDenunciasFeitasPor(Objects.requireNonNull(conta, "conta"));
  }
}
