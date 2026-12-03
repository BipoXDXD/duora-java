package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.perfil.BloqueioParaFoto;
import org.springframework.stereotype.Component;

/** Aplica a regra de bloqueio em qualquer sentido para visibilidade das fotos do perfil. */
@Component
class BloqueioDeModeracaoParaFoto implements BloqueioParaFoto {

  private final Bloqueios bloqueios;

  BloqueioDeModeracaoParaFoto(Bloqueios bloqueios) {
    this.bloqueios = bloqueios;
  }

  @Override
  public boolean bloqueado(ContaId a, ContaId b) {
    return bloqueios.bloqueado(a, b);
  }
}
