package bipotheking.net.duora.eventos;

/** Filtro de evento efêmero avaliado pelo escritor SSE imediatamente antes do envio na rede. */
public interface FiltroDeEventoEfemero {

  boolean permite(ContextoDeStream stream, String nome, String dadosJson);
}
