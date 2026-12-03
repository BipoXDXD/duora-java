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
 * Regra P3: titular que não está ativa some para todos; ativa, ela vê a própria foto nítida e quem
 * compartilha encontro ativo ou encerrado há no máximo 24h vê somente a borrada, salvo bloqueio em
 * qualquer sentido. Estranhos ou encontros além de 24h recebem {@link NivelDeAcesso#NENHUM}.
 */
@Component
public class AcessoAFotoPadrao implements AcessoAFoto {

  static final Duration JANELA_DO_PAR = Duration.ofHours(24);
  private static final BloqueioParaFoto SEM_BLOQUEIO = (a, b) -> false;

  private final ConsultaDeContas contas;
  private final RelacaoParaFoto relacao;
  private final Supplier<BloqueioParaFoto> bloqueio;

  public AcessoAFotoPadrao(ConsultaDeContas contas, RelacaoParaFoto relacao) {
    this(contas, relacao, () -> SEM_BLOQUEIO);
  }

  @Autowired
  AcessoAFotoPadrao(
      ConsultaDeContas contas, RelacaoParaFoto relacao, ObjectProvider<BloqueioParaFoto> bloqueio) {
    // Resolvido sob demanda para evitar ciclo na construção de singletons entre módulos.
    this(contas, relacao, () -> bloqueio.getIfAvailable(() -> SEM_BLOQUEIO));
  }

  private AcessoAFotoPadrao(
      ConsultaDeContas contas, RelacaoParaFoto relacao, Supplier<BloqueioParaFoto> bloqueio) {
    this.contas = contas;
    this.relacao = relacao;
    this.bloqueio = bloqueio;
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
    return relacao.compartilhamEncontroAtivoOuRecente(quemVe, titular, JANELA_DO_PAR)
        ? NivelDeAcesso.BORRADA
        : NivelDeAcesso.NENHUM;
  }
}
