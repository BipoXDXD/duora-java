package bipotheking.net.duora.chat.infra;

import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import bipotheking.net.duora.web.ArmazemDeImagens;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Apaga imagens de encontros encerrados há pelo menos 30 dias em lotes de até 1000, removendo os
 * arquivos somente depois do commit de cada lote.
 */
@Component
class RetencaoDasImagensDoEncontro implements PoliticaDeRetencao {

  private static final String CATEGORIA = "encontro";
  private static final Duration PRAZO = Duration.parse("P30D");

  private final ImagemEncontroJpaRepository jpa;
  private final ArmazemDeImagens armazem;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  RetencaoDasImagensDoEncontro(
      ImagemEncontroJpaRepository jpa,
      ArmazemDeImagens armazem,
      TransactionTemplate transacao,
      Clock relogio) {
    this.jpa = jpa;
    this.armazem = armazem;
    this.transacao = transacao;
    this.relogio = relogio;
  }

  @Override
  public String nome() {
    return "imagens-do-encontro";
  }

  @Override
  public Duration prazo() {
    return PRAZO;
  }

  @Override
  public int expirar(Instant limite) {
    OffsetDateTime antesDe = OffsetDateTime.ofInstant(limite, ZoneOffset.UTC);
    return Lotes.apagarAteAcabar(() -> {
      List<UUID> apagadas =
          Objects.requireNonNull(
              transacao.execute(status -> {
                List<UUID> ids = jpa.idsExpiradasEmLote(antesDe);
                if (ids.isEmpty()) {
                  return List.of();
                }
                jpa.apagarPorIds(ids);
                return ids;
              }));
      for (UUID id : apagadas) {
        armazem.apagar(CATEGORIA, id);
      }
      return apagadas.size();
    });
  }

  @Override
  public long tamanho() {
    OffsetDateTime antesDe =
        OffsetDateTime.ofInstant(relogio.instant().minus(PRAZO), ZoneOffset.UTC);
    return jpa.contarExpiradas(antesDe);
  }
}
