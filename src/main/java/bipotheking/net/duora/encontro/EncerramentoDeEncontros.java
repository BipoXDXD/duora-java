package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.AoBanirConta;
import bipotheking.net.duora.conta.AoSuspenderConta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.dominio.MotivoEncerramento;
import java.util.Objects;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

/**
 * Porta pública para encerrar encontros ativos por decisão de moderação, suspensão ou banimento de
 * conta.
 */
@Service
@Order(-900)
public class EncerramentoDeEncontros implements AoSuspenderConta, AoBanirConta {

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

  @Override
  public void aoSuspender(ContaId conta) {
    encontros.encerrarPor(Objects.requireNonNull(conta, "conta"), MotivoEncerramento.SUSPENSAO);
  }

  @Override
  public void aoBanir(ContaId conta) {
    encontros.encerrarPor(Objects.requireNonNull(conta, "conta"), MotivoEncerramento.BANIMENTO);
  }

  private static MotivoEncerramento motivoDoEvento(EncontroEncerrado.Motivo motivo) {
    return switch (motivo) {
      case TEMPO_ESGOTADO -> MotivoEncerramento.TEMPO_ESGOTADO;
      case ACORDO -> MotivoEncerramento.ACORDO;
      case SAIU -> MotivoEncerramento.SAIU;
      case DENUNCIA -> MotivoEncerramento.DENUNCIA;
      case BLOQUEIO -> MotivoEncerramento.BLOQUEIO;
      case SUSPENSAO -> MotivoEncerramento.SUSPENSAO;
      case BANIMENTO -> MotivoEncerramento.BANIMENTO;
      case CONVITE_EXPIROU -> MotivoEncerramento.CONVITE_EXPIROU;
      case CANCELADO -> MotivoEncerramento.CANCELADO;
    };
  }
}
