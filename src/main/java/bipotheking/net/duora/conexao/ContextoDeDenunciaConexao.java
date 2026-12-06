package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.ContextoResolvido;
import bipotheking.net.duora.moderacao.ResolvedorDeContexto;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Resolve somente a conexão ativa da pessoa, sem expor sua conversa. */
@Component
class ContextoDeDenunciaConexao implements ResolvedorDeContexto {

  private final RepositorioDeConexoes conexoes;

  ContextoDeDenunciaConexao(RepositorioDeConexoes conexoes) {
    this.conexoes = conexoes;
  }

  @Override
  public TipoDeContextoDenuncia tipo() {
    return TipoDeContextoDenuncia.CONEXAO;
  }

  @Override
  public Optional<ContextoResolvido> resolver(ContaId quem, String referencia) {
    try {
      return conexoes
          .ativaPorId(UUID.fromString(referencia), quem)
          .map(conexao -> new ContextoResolvido(conexao.par().outro(quem), Optional.empty()));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }
}
