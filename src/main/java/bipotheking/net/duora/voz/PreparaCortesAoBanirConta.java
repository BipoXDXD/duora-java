package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.AoBanirConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.CanalDeEventos;
import java.util.Objects;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Abre a coleta de cortes de voz e de eventos no banimento de conta antes dos ganchos de encontros
 * e conexões.
 */
@Component
@Order(-1900)
class PreparaCortesAoBanirConta implements AoBanirConta {

  private final CorteDeVoz corte;
  private final CanalDeEventos canal;

  PreparaCortesAoBanirConta(CorteDeVoz corte, CanalDeEventos canal) {
    this.corte = Objects.requireNonNull(corte);
    this.canal = Objects.requireNonNull(canal);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void aoBanir(ContaId conta) {
    corte.reunirNaTransacao();
    canal.reunirNaTransacao();
  }
}
