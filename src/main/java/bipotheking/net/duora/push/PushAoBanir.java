package bipotheking.net.duora.push;

import bipotheking.net.duora.conta.ContaBanida;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.push.dominio.RepositorioDeInscricoes;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Apaga as inscrições de Web Push e os avisos pendentes da conta banida na mesma transação. */
@Component
class PushAoBanir {

  private final RepositorioDeInscricoes repositorio;
  private final Outbox outbox;

  PushAoBanir(RepositorioDeInscricoes repositorio, Outbox outbox) {
    this.repositorio = Objects.requireNonNull(repositorio);
    this.outbox = Objects.requireNonNull(outbox);
  }

  @EventListener
  void aoBanir(ContaBanida evento) {
    repositorio.apagarDaConta(evento.conta());
    outbox.esquecerTitular(CargaDePush.titular(evento.conta()));
  }
}
