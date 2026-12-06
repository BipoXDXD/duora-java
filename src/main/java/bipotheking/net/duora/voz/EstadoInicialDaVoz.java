package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.EstadoInicial;
import bipotheking.net.duora.eventos.Evento;
import java.util.List;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Ao abrir o stream SSE, entrega apenas {@code voz.chamada} ({@code {chamadaId, versao}}) quando há
 * chamada autorizada em andamento para a conta; nunca recupera SDP nem estado completo.
 */
@Component
public class EstadoInicialDaVoz implements EstadoInicial {

  private final Chamadas chamadas;

  EstadoInicialDaVoz(@Lazy Chamadas chamadas) {
    this.chamadas = chamadas;
  }

  @Override
  public List<Evento> para(ContaId conta) {
    return chamadas.referenciaAtual(conta).map(List::of).orElseGet(List::of);
  }
}
