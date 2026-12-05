package bipotheking.net.duora.encontro;

import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.CorteDeVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Encerra a chamada de voz vinculada ao encontro antes dos listeners públicos. */
@Component
class VozAoEncerrarEncontro {

  private final CorteDeVoz corte;

  VozAoEncerrarEncontro(CorteDeVoz corte) {
    this.corte = Objects.requireNonNull(corte);
  }

  @EventListener
  @Order(900)
  @Transactional(propagation = Propagation.MANDATORY)
  void aoEncerrar(EncontroEncerrado evento) {
    corte.encerrarContextoJaAutorizado(
        new ContextoDeVoz(TipoDeContexto.ENCONTRO, evento.encontroId()));
  }
}
