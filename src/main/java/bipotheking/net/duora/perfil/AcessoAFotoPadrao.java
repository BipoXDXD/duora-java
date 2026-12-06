package bipotheking.net.duora.perfil;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContaResumo;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Regras P3/P4: titular que não está ativa some para todos; ativa, ela vê a própria foto nítida e
 * quem compartilha encontro ativo ou encerrado há no máximo 24h vê somente a borrada, salvo
 * bloqueio em qualquer sentido. Uma conexão atual, com ambas as contas ativas e sem bloqueio,
 * libera a nítida. Estranhos ou encontros além de 24h recebem {@link NivelDeAcesso#NENHUM}.
 */
@Component
public class AcessoAFotoPadrao implements AcessoAFoto {

  static final Duration JANELA_DO_PAR = Duration.ofHours(24);
  private static final BloqueioParaFoto SEM_BLOQUEIO = (a, b) -> false;
  private static final ConexaoParaFoto SEM_CONEXAO = (a, b) -> false;

  private final ConsultaDeContas contas;
  private final RelacaoParaFoto relacao;
  private final Supplier<BloqueioParaFoto> bloqueio;
  private final Supplier<ConexaoParaFoto> conexao;

  public AcessoAFotoPadrao(ConsultaDeContas contas, RelacaoParaFoto relacao) {
    this(contas, relacao, () -> SEM_BLOQUEIO, () -> SEM_CONEXAO);
  }

  @Autowired
  AcessoAFotoPadrao(
      ConsultaDeContas contas,
      RelacaoParaFoto relacao,
      ObjectProvider<BloqueioParaFoto> bloqueio,
      ObjectProvider<ConexaoParaFoto> conexao) {
    // Resolvido sob demanda para evitar ciclo na construção de singletons entre módulos.
    this(
        contas,
        relacao,
        () -> bloqueio.getIfAvailable(() -> SEM_BLOQUEIO),
        () -> conexao.getIfAvailable(() -> SEM_CONEXAO));
  }

  private AcessoAFotoPadrao(
      ConsultaDeContas contas,
      RelacaoParaFoto relacao,
      Supplier<BloqueioParaFoto> bloqueio,
      Supplier<ConexaoParaFoto> conexao) {
    this.contas = contas;
    this.relacao = relacao;
    this.bloqueio = bloqueio;
    this.conexao = conexao;
  }

  @Override
  public NivelDeAcesso nivel(ContaId quemVe, ContaId titular) {
    boolean ativa = contas.porId(titular).map(ContaResumo::ativa).orElse(false);
    if (!ativa) {
      return NivelDeAcesso.NENHUM;
    }
    if (quemVe.equals(titular)) {
      return NivelDeAcesso.NITIDA;
    }
    if (bloqueio.get().bloqueado(quemVe, titular)) {
      return NivelDeAcesso.NENHUM;
    }
    if (conexao.get().ativaEntre(quemVe, titular)) {
      return NivelDeAcesso.NITIDA;
    }
    return relacao.compartilhamEncontroAtivoOuRecente(quemVe, titular, JANELA_DO_PAR)
        ? NivelDeAcesso.BORRADA
        : NivelDeAcesso.NENHUM;
  }
}
