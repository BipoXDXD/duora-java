package bipotheking.net.duora.conexao.dominio;

import java.util.Objects;
import java.util.Optional;

/** Regras puras do desfecho privado entre duas respostas opcionais do encontro. */
public final class RegrasDeDecisao {

  private RegrasDeDecisao() {}

  public static DesfechoDaDecisao desfecho(Optional<Resposta> a, Optional<Resposta> b) {
    Objects.requireNonNull(a, "a");
    Objects.requireNonNull(b, "b");
    if (a.filter(Resposta.NAO::equals).isPresent() || b.filter(Resposta.NAO::equals).isPresent()) {
      return DesfechoDaDecisao.VETO;
    }
    if (a.isEmpty() || b.isEmpty()) {
      return DesfechoDaDecisao.PENDENTE;
    }
    if (a.get() == Resposta.SIM && b.get() == Resposta.SIM) {
      return DesfechoDaDecisao.CONEXAO;
    }
    return DesfechoDaDecisao.REENCONTRO_LIBERADO;
  }
}
