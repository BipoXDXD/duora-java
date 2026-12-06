package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeDecisoes;
import bipotheking.net.duora.encontro.ConsultaDeEncontros;
import bipotheking.net.duora.encontro.EncontroEncerrado;
import java.time.Duration;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Abre a janela privada de decisão (24 h) quando um encontro que chegou a andamento se encerra. */
@Component
class AbreDecisaoAoEncerrar {

  static final Duration JANELA = Duration.ofHours(24);

  private final RepositorioDeDecisoes decisoes;
  private final ConsultaDeEncontros encontros;

  AbreDecisaoAoEncerrar(RepositorioDeDecisoes decisoes, ConsultaDeEncontros encontros) {
    this.decisoes = decisoes;
    this.encontros = encontros;
  }

  @EventListener
  void aoEncerrar(EncontroEncerrado evento) {
    if (evento.motivo() == EncontroEncerrado.Motivo.CANCELADO
        || evento.motivo() == EncontroEncerrado.Motivo.CONVITE_EXPIROU
        || evento.motivo() == EncontroEncerrado.Motivo.SUSPENSAO
        || evento.motivo() == EncontroEncerrado.Motivo.BANIMENTO) {
      return;
    }
    boolean chegouEmAndamento =
        encontros
            .porId(evento.encontroId())
            .map(ConsultaDeEncontros.EncontroResumo::chegouEmAndamento)
            .orElse(false);
    if (!chegouEmAndamento) {
      return;
    }
    UUID encontroId = UUID.fromString(evento.encontroId());
    decisoes.abrirJanelaSeInexistente(encontroId, evento.em(), evento.em().plus(JANELA));
  }
}
