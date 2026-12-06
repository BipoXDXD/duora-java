package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.LimpezaDeConversa;
import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Conversa invisível é conservada por 30 dias após desfazer, para denúncia sem histórico público.
 */
@Component
class RetencaoDeConversaDesfeita implements PoliticaDeRetencao {

  private static final Duration PRAZO = Duration.ofDays(30);
  private final LimpezaDeConversa limpeza;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  RetencaoDeConversaDesfeita(
      LimpezaDeConversa limpeza, TransactionTemplate transacao, Clock relogio) {
    this.limpeza = limpeza;
    this.transacao = transacao;
    this.relogio = relogio;
  }

  @Override
  public String nome() {
    return "conversa-desfeita";
  }

  @Override
  public Duration prazo() {
    return PRAZO;
  }

  @Override
  public int expirar(Instant limite) {
    return Lotes.apagarAteAcabar(() ->
        Objects.requireNonNull(transacao.execute(_ -> limpeza.apagarExpiradas(limite, 1000))));
  }

  @Override
  public long tamanho() {
    return limpeza.contarExpiradas(relogio.instant().minus(PRAZO));
  }
}
