package bipotheking.net.duora.conexao;

import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import java.util.List;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** O aviso durável vem depois dos consumidores transacionais dos recursos revogados. */
@Component
class AvisaConexaoDesfeita {

  private final CanalDeEventos canal;

  AvisaConexaoDesfeita(CanalDeEventos canal) {
    this.canal = canal;
  }

  record Referencia(UUID conexaoId) {}

  @EventListener
  @Order(1000)
  void avisar(ConexaoDesfeita desfeita) {
    Evento evento = new Evento("conexao.desfeita", new Referencia(desfeita.conexaoId()));
    canal.publicar(
        List.of(
            new Envio(desfeita.par().menor(), evento), new Envio(desfeita.par().maior(), evento)));
  }
}
