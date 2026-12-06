package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.pareamento.ParDeContas;
import java.util.Objects;

/** Par autorizado de contas participantes de uma chamada de voz. */
public record ParticipantesDaVoz(ParDeContas par) {

  public ParticipantesDaVoz {
    Objects.requireNonNull(par, "par");
  }

  public static ParticipantesDaVoz de(ContaId a, ContaId b) {
    return new ParticipantesDaVoz(ParDeContas.de(a, b));
  }

  public boolean contem(ContaId conta) {
    return par.contem(conta);
  }

  public ContaId outro(ContaId conta) {
    return par.outro(conta);
  }
}
