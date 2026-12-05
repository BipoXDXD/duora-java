package bipotheking.net.duora.conexao;

import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.CorteDeVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Encerra a chamada de voz associada à conexão antes da publicação do evento público. */
@Component
class VozAoDesfazerConexao {

  private final CorteDeVoz corte;

  VozAoDesfazerConexao(CorteDeVoz corte) {
    this.corte = Objects.requireNonNull(corte);
  }

  @EventListener
  @Order(900)
  @Transactional(propagation = Propagation.MANDATORY)
  void aoDesfazer(ConexaoDesfeita evento) {
    corte.encerrarContextoJaAutorizado(
        new ContextoDeVoz(TipoDeContexto.CONEXAO, evento.conexaoId().toString()));
  }
}
