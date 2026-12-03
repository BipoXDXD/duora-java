package bipotheking.net.duora.encontro.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.RetratoGravado.ParticipanteGravado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoConvidado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoPresenca;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.EmAndamento;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.Encerrado;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Fase;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Retrato puro do encontro e suas invariantes estruturais. */
public record RetratoDoEncontro(
    FaseDoEncontro fase,
    Estado jogo,
    Map<Assento, ParticipanteGravado> participantes,
    Set<Assento> consentimentoDeImagens) {

  public RetratoDoEncontro {
    Objects.requireNonNull(fase);
    Objects.requireNonNull(jogo);
    participantes = Map.copyOf(participantes);
    consentimentoDeImagens = Set.copyOf(consentimentoDeImagens);
    Map<Assento, ParticipanteGravado> mapa = participantes;
    if (!mapa.containsKey(Assento.A)) {
      throw new IllegalArgumentException("Encontro sem criador no assento A");
    }
    Set<ContaId> contas = new HashSet<>();
    mapa.forEach((assento, participante) -> {
      Objects.requireNonNull(assento);
      Objects.requireNonNull(participante);
      if (assento != participante.assento() || !contas.add(participante.conta())) {
        throw new IllegalArgumentException("Participante inconsistente no retrato");
      }
    });
    if (!mapa.keySet().containsAll(consentimentoDeImagens)) {
      throw new IllegalArgumentException("Consentimento fora dos participantes");
    }
    if (!(jogo.fase() instanceof Fase.AguardandoPar)
        && !mapa.keySet().containsAll(Set.of(Assento.A, Assento.B))) {
      throw new IllegalArgumentException("Jogo iniciado sem os dois participantes");
    }
    switch (fase) {
      case AguardandoConvidado _ -> {
        if (mapa.containsKey(Assento.B)) {
          throw new IllegalArgumentException("Aguardando convidado já tem participante B");
        }
      }
      case AguardandoPresenca p -> {
        if (!mapa.keySet().containsAll(Set.of(Assento.A, Assento.B))
            || !mapa.keySet().containsAll(p.presentes())) {
          throw new IllegalArgumentException("Aguardando presença inconsistente");
        }
      }
      case EmAndamento e -> {
        if (!mapa.keySet().containsAll(Set.of(Assento.A, Assento.B))) {
          throw new IllegalArgumentException("Em andamento sem os dois participantes");
        }
        e.pedido()
            .ifPresent(pedido -> {
              if (!mapa.containsKey(pedido.de())) {
                throw new IllegalArgumentException("Pedido de assento ausente");
              }
            });
      }
      case Encerrado e ->
          e.quem()
              .ifPresent(quem -> {
                if (!mapa.containsKey(quem)) {
                  throw new IllegalArgumentException("Encerramento por assento ausente");
                }
              });
    }
  }

  public RetratoDoEncontro comFase(FaseDoEncontro novaFase) {
    return new RetratoDoEncontro(novaFase, jogo, participantes, consentimentoDeImagens);
  }

  public RetratoDoEncontro comConsentimentoDeImagens(Set<Assento> novoConsentimento) {
    return new RetratoDoEncontro(fase, jogo, participantes, novoConsentimento);
  }
}
