package bipotheking.net.duora.encontro;

import bipotheking.net.duora.encontro.dominio.MotivoEncerramento;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.VetosDePar;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Veta o par na mesma transação quando uma das pessoas sai unilateralmente. */
@Component
class VetoDeSaidaDoEncontro {
  private final VetosDePar vetos;

  VetoDeSaidaDoEncontro(VetosDePar vetos) {
    this.vetos = vetos;
  }

  @EventListener
  void aoEncerrar(EncontroEncerrado evento) {
    if (evento.motivo() == MotivoEncerramento.SAIU) {
      vetos.vetar(evento.par(), MotivoVeto.SAIDA);
    }
  }
}
