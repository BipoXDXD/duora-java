package bipotheking.net.duora.voz.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.voz.ClienteDeVoz;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.EstadoDaChamada;
import bipotheking.net.duora.voz.ParticipantesDaVoz;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Estado compartilhado mínimo de uma chamada de voz e suas ocupações por conta. */
public record Chamada(
    UUID id,
    ContextoDeVoz contexto,
    ParticipantesDaVoz participantes,
    ContaId iniciador,
    EstadoDaChamada estado,
    Instant criadaEm,
    Optional<Instant> toqueAte,
    Optional<Instant> encerradaEm,
    long negociacao,
    long versao,
    Optional<Ocupacao> ocupacaoA,
    Optional<Ocupacao> ocupacaoB) {

  public Chamada {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(participantes, "participantes");
    Objects.requireNonNull(iniciador, "iniciador");
    if (!participantes.contem(iniciador)) {
      throw new IllegalArgumentException("iniciador deve pertencer aos participantes");
    }
    Objects.requireNonNull(estado, "estado");
    Objects.requireNonNull(criadaEm, "criadaEm");
    Objects.requireNonNull(toqueAte, "toqueAte");
    Objects.requireNonNull(encerradaEm, "encerradaEm");
    if (estado.viva() != encerradaEm.isEmpty()) {
      throw new IllegalArgumentException("estado vivo exige ausência de encerradaEm");
    }
    if (negociacao < 0) {
      throw new IllegalArgumentException("negociacao deve ser não negativa");
    }
    if (versao < 0) {
      throw new IllegalArgumentException("versao deve ser não negativa");
    }
    Objects.requireNonNull(ocupacaoA, "ocupacaoA");
    Objects.requireNonNull(ocupacaoB, "ocupacaoB");
    ocupacaoA.ifPresent(o -> {
      if (!o.conta().equals(participantes.par().menor())) {
        throw new IllegalArgumentException("ocupacaoA deve corresponder à conta menor do par");
      }
    });
    ocupacaoB.ifPresent(o -> {
      if (!o.conta().equals(participantes.par().maior())) {
        throw new IllegalArgumentException("ocupacaoB deve corresponder à conta maior do par");
      }
    });
  }

  public Optional<Ocupacao> ocupacaoDe(ContaId conta) {
    if (conta.equals(participantes.par().menor())) {
      return ocupacaoA;
    }
    if (conta.equals(participantes.par().maior())) {
      return ocupacaoB;
    }
    throw new IllegalArgumentException("conta fora da chamada");
  }

  public boolean educadoPara(ContaId conta) {
    if (!participantes.contem(conta)) {
      throw new IllegalArgumentException("conta fora da chamada");
    }
    return !iniciador.equals(conta);
  }

  /** Ocupação exclusiva de uma conta dentro da chamada viva. */
  public record Ocupacao(
      ContaId conta, Optional<ClienteDeVoz> dono, Instant venceEm, boolean microfone, long versao) {

    public Ocupacao {
      Objects.requireNonNull(conta, "conta");
      Objects.requireNonNull(dono, "dono");
      Objects.requireNonNull(venceEm, "venceEm");
      if (dono.isEmpty() && microfone) {
        throw new IllegalArgumentException("ocupação sem dono não pode ter microfone ligado");
      }
      if (versao < 0) {
        throw new IllegalArgumentException("versao da ocupação deve ser não negativa");
      }
    }
  }
}
