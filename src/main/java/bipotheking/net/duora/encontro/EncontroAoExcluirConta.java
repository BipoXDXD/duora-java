package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.AoExcluirConta;
import bipotheking.net.duora.conta.ContaId;
import java.util.Objects;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Garante o encerramento dos encontros da conta excluída (avisando o outro com {@code TERMINOU}) e
 * a remoção da participação histórica caso o gancho da sala não tenha rodado antes.
 */
@Component
@Order(-900)
class EncontroAoExcluirConta implements AoExcluirConta {

  private final Encontros encontros;

  EncontroAoExcluirConta(Encontros encontros) {
    this.encontros = Objects.requireNonNull(encontros);
  }

  @Override
  public void excluir(ContaId conta) {
    encontros.cancelarDaContaExcluida(Objects.requireNonNull(conta));
  }
}
