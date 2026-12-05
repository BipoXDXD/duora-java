package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.moderacao.RepositorioDeClipesDeVoz;
import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Expira clipes de denúncias resolvidas há pelo menos 30 dias em lotes de até 1000. */
@Component
class RetencaoDeClipesDeVoz implements PoliticaDeRetencao {

  private static final Duration PRAZO = Duration.ofDays(30);
  private static final int LOTE = 1000;

  private final RepositorioDeClipesDeVoz clipes;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  RetencaoDeClipesDeVoz(
      RepositorioDeClipesDeVoz clipes, TransactionTemplate transacao, Clock relogio) {
    this.clipes = clipes;
    this.transacao = transacao;
    this.relogio = relogio;
  }

  @Override
  public String nome() {
    return "clipes-de-voz";
  }

  @Override
  public Duration prazo() {
    return PRAZO;
  }

  @Override
  public int expirar(Instant limite) {
    return Lotes.apagarAteAcabar(() ->
        Objects.requireNonNull(transacao.execute(_ -> clipes.expirarResolvidas(limite, LOTE))));
  }

  @Override
  public long tamanho() {
    return clipes.contarExpiradas(relogio.instant().minus(PRAZO));
  }
}
