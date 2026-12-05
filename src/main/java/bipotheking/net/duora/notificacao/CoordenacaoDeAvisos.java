package bipotheking.net.duora.notificacao;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Autoridade durável de intenção, claim e permissão curta; nunca transporta texto de conversa. */
public interface CoordenacaoDeAvisos {
  enum TipoDeAviso {
    MENSAGEM,
    LEMBRETE,
    CHAMADA
  }

  enum SituacaoDoClaim {
    RESERVADO,
    OCUPADO,
    TERMINAL
  }

  enum SituacaoDoDespacho {
    LIBERADO,
    AGUARDAR,
    TERMINAL
  }

  enum ResultadoDaTentativa {
    ENTREGUE,
    FALHOU,
    INCERTO
  }

  record ReservaDeAviso(UUID id, UUID token, Instant claimAte, Instant limiteEm) {}

  record ClaimDeAviso(SituacaoDoClaim situacao, Optional<ReservaDeAviso> reserva) {}

  record DespachoDeAviso(
      SituacaoDoDespacho situacao,
      Optional<UUID> tentativaId,
      Optional<Instant> tentarApos,
      Optional<Instant> validaAte) {}

  record ContextoDoAviso(UUID destino, TipoDeAviso tipo, Optional<UUID> conexaoId) {}

  record PendenciaDoAviso(UUID conexaoId, String id) {}

  record CandidatoDeLembrete(UUID destino, List<PendenciaDoAviso> pendencias) {}

  UUID registrarIntencaoDeMensagem(UUID destino, UUID conexaoId, UUID mensagemId, Instant criadaEm);

  UUID registrarIntencaoDeChamada(UUID destino, UUID conexaoId, UUID chamadaId, Instant expiraEm);

  ClaimDeAviso reivindicar(UUID id);

  DespachoDeAviso autorizarDespacho(UUID id, UUID token);

  boolean permissaoVigente(UUID id, UUID token, UUID tentativaId);

  boolean concluirTentativa(UUID id, UUID token, UUID tentativaId, ResultadoDaTentativa resultado);

  Optional<ContextoDoAviso> contexto(UUID id);

  Instant agora();

  void excluirDaConta(UUID conta);

  void descartarChamadas(UUID chamadaId);

  boolean reservarLembrete(
      UUID destino, List<PendenciaDoAviso> pendencias, LocalDate dia, Instant agora);

  List<CandidatoDeLembrete> candidatosDeLembrete(Optional<UUID> depois, int limite);
}
