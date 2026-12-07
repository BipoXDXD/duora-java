package bipotheking.net.duora.piloto;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.ParticipacaoEmEncontros;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.piloto.dominio.Comentario;
import bipotheking.net.duora.piloto.dominio.RepositorioDeFeedback;
import bipotheking.net.duora.piloto.dominio.RespostaDeFeedback;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Serviço de feedback opcional pós-encontro, limitado a 7 dias após o encerramento. */
@Service
public class Feedbacks {

  static final Duration PRAZO = Duration.ofDays(7);

  private final RepositorioDeFeedback repositorio;
  private final ParticipacaoEmEncontros participacao;
  private final Clock relogio;

  Feedbacks(
      RepositorioDeFeedback repositorio, ParticipacaoEmEncontros participacao, Clock relogio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.participacao = Objects.requireNonNull(participacao, "participacao");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  @Transactional(readOnly = true)
  public boolean podeEnviar(String encontroId, ContaId conta) {
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(conta, "conta");
    Optional<Instant> encerradoEm = participacao.encerradoEmSeParticipou(encontroId, conta);
    if (encerradoEm.isEmpty()) {
      return false;
    }
    if (relogio.instant().isAfter(encerradoEm.get().plus(PRAZO))) {
      return false;
    }
    return !repositorio.existe(UUID.fromString(encontroId), conta);
  }

  @Transactional
  public void registrar(
      String encontroId,
      ContaId conta,
      RespostaDeFeedback resposta,
      Optional<Comentario> comentario) {
    Objects.requireNonNull(encontroId, "encontroId");
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(resposta, "resposta");
    Objects.requireNonNull(comentario, "comentario");

    Instant encerradoEm =
        participacao
            .encerradoEmSeParticipou(encontroId, conta)
            .orElseThrow(CodigoPiloto.ENCONTRO_INEXISTENTE::erro);
    Instant agora = relogio.instant();
    if (agora.isAfter(encerradoEm.plus(PRAZO))) {
      throw CodigoPiloto.FEEDBACK_FORA_DO_PRAZO.erro();
    }
    boolean inseriu =
        repositorio.inserir(UUID.fromString(encontroId), conta, resposta, comentario, agora);
    if (!inseriu) {
      throw CodigoPiloto.FEEDBACK_JA_REGISTRADO.erro();
    }
  }

  @Transactional(readOnly = true)
  public Map<RespostaDeFeedback, Long> contarPorDia(IntervaloDeDia dia, Set<ContaId> excluir) {
    Objects.requireNonNull(dia, "dia");
    Objects.requireNonNull(excluir, "excluir");
    return repositorio.contarPorDia(dia, excluir);
  }
}
