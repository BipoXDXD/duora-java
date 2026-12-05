package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContaResumo;
import bipotheking.net.duora.voz.AutorizacaoDeVoz;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.ParticipantesDaVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Autorização de voz para o contexto {@code ENCONTRO} delegada ao módulo dono {@code encontro}. */
@Component
class AutorizacaoDeVozDoEncontro implements AutorizacaoDeVoz {

  private final ConsultaDeEncontros consulta;
  private final Encontros encontros;
  private final ConsultaDeContas contas;

  AutorizacaoDeVozDoEncontro(
      ConsultaDeEncontros consulta, Encontros encontros, ConsultaDeContas contas) {
    this.consulta = Objects.requireNonNull(consulta);
    this.encontros = Objects.requireNonNull(encontros);
    this.contas = Objects.requireNonNull(contas);
  }

  @Override
  public TipoDeContexto tipo() {
    return TipoDeContexto.ENCONTRO;
  }

  @Override
  public Optional<ParticipantesDaVoz> participantesAtivos(ContextoDeVoz contexto, ContaId conta) {
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(conta, "conta");
    if (contexto.tipo() != TipoDeContexto.ENCONTRO) {
      return Optional.empty();
    }
    return validarSituacao(consulta.situacaoParaChat(conta), contexto, conta);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public ParticipantesDaVoz exigirAtivoParaAtualizar(ContextoDeVoz contexto, ContaId conta) {
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(conta, "conta");
    if (contexto.tipo() != TipoDeContexto.ENCONTRO) {
      throw CodigoEncontro.FORA_DE_ENCONTRO.erro();
    }
    // Ordem de guardas: registry somente para ENCONTRO antes da leitura compartilhada do encontro.
    encontros.travarEstado();
    return validarSituacao(consulta.situacaoParaChatEmEscrita(conta), contexto, conta)
        .orElseThrow(CodigoEncontro.FORA_DE_ENCONTRO::erro);
  }

  private Optional<ParticipantesDaVoz> validarSituacao(
      SituacaoDoEncontro situacao, ContextoDeVoz contexto, ContaId conta) {
    if (!(situacao instanceof SituacaoDoEncontro.EmAndamento andamento)) {
      return Optional.empty();
    }
    if (!andamento.encontroId().toString().equals(contexto.id())) {
      return Optional.empty();
    }
    List<ContaId> participantes = andamento.participantes();
    if (participantes.size() != 2
        || participantes.get(0).equals(participantes.get(1))
        || !participantes.contains(conta)) {
      return Optional.empty();
    }
    var resumos = contas.porIds(participantes);
    if (resumos.size() != 2 || !resumos.values().stream().allMatch(ContaResumo::ativa)) {
      return Optional.empty();
    }
    return Optional.of(ParticipantesDaVoz.de(participantes.get(0), participantes.get(1)));
  }
}
