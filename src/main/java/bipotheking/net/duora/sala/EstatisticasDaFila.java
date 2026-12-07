package bipotheking.net.duora.sala;

import bipotheking.net.duora.nucleo.IntervaloDeDia;

/** Porta de estatísticas da fila de espera ao vivo e histórica. */
public interface EstatisticasDaFila {

  EsperaAtualDaFila agora();

  long esperaMaximaPorVagaSegundos(IntervaloDeDia dia);
}
