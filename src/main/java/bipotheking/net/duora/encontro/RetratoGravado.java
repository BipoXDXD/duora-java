package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.perfil.FotoId;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Dados persistidos do encontro no JSONB V80. */
public record RetratoGravado(
    String faseDoEncontro,
    Estado jogo,
    Map<Assento, ParticipanteGravado> participantes,
    Optional<PedidoDeEncerrarGravado> pedidoDeEncerrar,
    Set<Assento> consentimentoDeImagens,
    Optional<FaseDoEncontro> faseNativa,
    boolean avisoFinalEnviado) {

  public RetratoGravado {
    Objects.requireNonNull(faseDoEncontro);
    Objects.requireNonNull(jogo);
    participantes = Map.copyOf(participantes);
    Objects.requireNonNull(pedidoDeEncerrar);
    consentimentoDeImagens = Set.copyOf(consentimentoDeImagens);
    Objects.requireNonNull(faseNativa);
  }

  public RetratoGravado(
      String faseDoEncontro,
      Estado jogo,
      Map<Assento, ParticipanteGravado> participantes,
      Optional<PedidoDeEncerrarGravado> pedidoDeEncerrar,
      Set<Assento> consentimentoDeImagens) {
    this(
        faseDoEncontro,
        jogo,
        participantes,
        pedidoDeEncerrar,
        consentimentoDeImagens,
        Optional.empty(),
        false);
  }

  @Override
  public String toString() {
    return "RetratoGravado[versao=" + jogo.versao() + "]";
  }

  /** Ausência de foto eleita é explícita e não autoriza uma consulta posterior ao perfil. */
  public record ParticipanteGravado(
      Assento assento, ContaId conta, String apelido, Optional<FotoId> fotoEleita) {
    public ParticipanteGravado {
      Objects.requireNonNull(assento);
      Objects.requireNonNull(conta);
      Objects.requireNonNull(apelido);
      Objects.requireNonNull(fotoEleita);
    }

    @Override
    public String toString() {
      return "ParticipanteGravado[assento=" + assento + "]";
    }
  }

  /** Representação de dados do pedido de encerramento persistido no JSONB. */
  public record PedidoDeEncerrarGravado(Assento de, Instant em) {
    public PedidoDeEncerrarGravado {
      Objects.requireNonNull(de);
      Objects.requireNonNull(em);
    }
  }
}
