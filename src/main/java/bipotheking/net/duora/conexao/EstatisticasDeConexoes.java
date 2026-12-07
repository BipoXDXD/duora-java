package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import java.util.Set;

/** Porta de estatísticas diárias de decisões pós-encontro, conexões e conversas iniciadas. */
public interface EstatisticasDeConexoes {

  ContagemDeConexoes contar(IntervaloDeDia dia, Set<ContaId> excluir);
}
