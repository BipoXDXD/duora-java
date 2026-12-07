package bipotheking.net.duora.piloto;

import bipotheking.net.duora.piloto.dominio.RepositorioDeFeedback;
import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Expira apenas o texto livre ({@code comentario}) do feedback pós-encontro após 90 dias,
 * preservando a resposta agregada para análise do piloto.
 */
@Component
class RetencaoDeComentarios implements PoliticaDeRetencao {

  private static final Duration PRAZO = Duration.parse("P90D");
  private static final int TAMANHO_LOTE = 1000;

  private final RepositorioDeFeedback repositorio;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  RetencaoDeComentarios(
      RepositorioDeFeedback repositorio, TransactionTemplate transacao, Clock relogio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.transacao = Objects.requireNonNull(transacao, "transacao");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  @Override
  public String nome() {
    return "feedback-comentarios";
  }

  @Override
  public Duration prazo() {
    return PRAZO;
  }

  @Override
  public int expirar(Instant limite) {
    Objects.requireNonNull(limite, "limite");
    return Lotes.apagarAteAcabar(() ->
        Objects.requireNonNull(
            transacao.execute(_ -> repositorio.zerarComentariosLote(limite, TAMANHO_LOTE))));
  }

  @Override
  public long tamanho() {
    return repositorio.contarComentariosVencidos(relogio.instant().minus(PRAZO));
  }
}
