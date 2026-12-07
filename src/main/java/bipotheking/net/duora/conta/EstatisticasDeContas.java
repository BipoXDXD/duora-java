package bipotheking.net.duora.conta;

import bipotheking.net.duora.nucleo.IntervaloDeDia;
import java.util.Set;

/** Porta de estatísticas diárias de cadastros concluídos. */
public interface EstatisticasDeContas {

  int contasNovas(IntervaloDeDia dia, Set<ContaId> excluir);
}
