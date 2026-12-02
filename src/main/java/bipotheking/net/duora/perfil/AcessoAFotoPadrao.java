package bipotheking.net.duora.perfil;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContaResumo;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Regra P3: titular que não está ativa some para todos; ativa, ela vê a própria foto nítida e quem
 * compartilha encontro ativo ou encerrado há no máximo 24h vê somente a borrada. Estranhos ou
 * encontros além de 24h recebem {@link NivelDeAcesso#NENHUM}.
 */
@Component
public class AcessoAFotoPadrao implements AcessoAFoto {

  static final Duration JANELA_DO_PAR = Duration.ofHours(24);

  private final ConsultaDeContas contas;
  private final RelacaoParaFoto relacao;

  public AcessoAFotoPadrao(ConsultaDeContas contas, RelacaoParaFoto relacao) {
    this.contas = contas;
    this.relacao = relacao;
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
    return relacao.compartilhamEncontroAtivoOuRecente(quemVe, titular, JANELA_DO_PAR)
        ? NivelDeAcesso.BORRADA
        : NivelDeAcesso.NENHUM;
  }
}
