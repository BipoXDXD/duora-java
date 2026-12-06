package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.encontro.EncerramentoDeEncontros;
import bipotheking.net.duora.encontro.EncontroEncerrado;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Encerra o encontro ativo do par imediatamente quando há denúncia ou bloqueio. */
@Component
class EfeitosDaModeracaoNoEncontro {

  private final EncerramentoDeEncontros encerramentos;

  EfeitosDaModeracaoNoEncontro(EncerramentoDeEncontros encerramentos) {
    this.encerramentos = encerramentos;
  }

  @EventListener
  @Order(-1000)
  void aoDenunciar(DenunciaRegistrada evento) {
    if (evento.motivo() == MotivoDenuncia.PARECE_MENOR) {
      return;
    }
    encerramentos.encerrarAtivoDoPar(
        evento.denunciante(), evento.denunciado(), EncontroEncerrado.Motivo.DENUNCIA);
  }

  @EventListener
  @Order(-1000)
  void aoBloquear(BloqueioRegistrado evento) {
    encerramentos.encerrarAtivoDoPar(
        evento.quem(), evento.alvo(), EncontroEncerrado.Motivo.BLOQUEIO);
  }
}
