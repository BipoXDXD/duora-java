package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import java.util.Set;

/** Porta de estatísticas diárias dos encontros persistidos. */
public interface EstatisticasDeEncontros {

  ContagemDeEncontros contar(IntervaloDeDia dia, Set<ContaId> excluir);
}
