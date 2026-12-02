package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContaSuspensa;
import bipotheking.net.duora.encontro.dominio.MotivoEncerramento;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/** Porta pública para encerrar encontros ativos por decisão de moderação ou suspensão de conta. */
@Service
public class EncerramentoDeEncontros {

  private final Encontros encontros;

  EncerramentoDeEncontros(Encontros encontros) {
    this.encontros = Objects.requireNonNull(encontros);
  }

  public void encerrarAtivoDoPar(ContaId quem, ContaId outro, EncontroEncerrado.Motivo motivo) {
    encontros.encerrarAtivoDoPar(
        Objects.requireNonNull(quem, "quem"),
        Objects.requireNonNull(outro, "outro"),
        motivoDoEvento(Objects.requireNonNull(motivo, "motivo")));
  }

  @EventListener
  void aoSuspender(ContaSuspensa evento) {
    encontros.encerrarPor(evento.conta(), MotivoEncerramento.SUSPENSAO);
  }

  private static MotivoEncerramento motivoDoEvento(EncontroEncerrado.Motivo motivo) {
    return switch (motivo) {
      case TEMPO_ESGOTADO -> MotivoEncerramento.TEMPO_ESGOTADO;
      case ACORDO -> MotivoEncerramento.ACORDO;
      case SAIU -> MotivoEncerramento.SAIU;
      case DENUNCIA -> MotivoEncerramento.DENUNCIA;
      case BLOQUEIO -> MotivoEncerramento.BLOQUEIO;
      case SUSPENSAO -> MotivoEncerramento.SUSPENSAO;
      case CONVITE_EXPIROU -> MotivoEncerramento.CONVITE_EXPIROU;
      case CANCELADO -> MotivoEncerramento.CANCELADO;
    };
  }
}
