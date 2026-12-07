package bipotheking.net.duora.moderacao;

import java.util.Map;
import java.util.Objects;

/** Contagem diária de denúncias, banimentos, resoluções no SLA e pendência P0 vencida. */
public record ContagemDeModeracao(
    Map<MotivoDenuncia, Integer> denunciasPorMotivo,
    int banimentos,
    int resolvidas,
    int noPrazo,
    boolean urgenteVencida) {

  public ContagemDeModeracao {
    Objects.requireNonNull(denunciasPorMotivo, "denunciasPorMotivo");
    denunciasPorMotivo = Map.copyOf(denunciasPorMotivo);
  }
}
