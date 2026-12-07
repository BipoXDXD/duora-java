package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import java.util.Set;

/** Porta de estatísticas diárias de moderação e cumprimento de SLA. */
public interface EstatisticasDeModeracao {

  ContagemDeModeracao contar(IntervaloDeDia dia, Set<ContaId> excluir);
}
