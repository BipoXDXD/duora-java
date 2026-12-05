package bipotheking.net.duora.push.infra;

import bipotheking.net.duora.notificacao.AvisoDeConversa;
import bipotheking.net.duora.notificacao.ProcessadorDeOutbox;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** O lembrete usa a mesma permissão durável e o mesmo transporte, com tipo de outbox próprio. */
@Component
class ProcessadorDeLembreteDeConversa implements ProcessadorDeOutbox<AvisoDeConversa.Carga> {
  private final ManipuladorDeAvisoDeConversa manipulador;

  ProcessadorDeLembreteDeConversa(ManipuladorDeAvisoDeConversa manipulador) {
    this.manipulador = manipulador;
  }

  @Override
  public String tipo() {
    return "lembrete-de-conversa";
  }

  @Override
  public Class<AvisoDeConversa.Carga> tipoDaCarga() {
    return AvisoDeConversa.Carga.class;
  }

  @Override
  public void processar(AvisoDeConversa.Carga carga, UUID idDaMensagem) {
    manipulador.processar(carga, idDaMensagem);
  }
}
