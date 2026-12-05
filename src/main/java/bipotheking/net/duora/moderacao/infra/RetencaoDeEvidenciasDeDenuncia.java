package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Só a evidência de denúncia resolvida com data conhecida vence; a denúncia permanece. */
@Component
class RetencaoDeEvidenciasDeDenuncia implements PoliticaDeRetencao {

  private static final Duration PRAZO = Duration.ofDays(30);
  private final EntityManager entidades;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  RetencaoDeEvidenciasDeDenuncia(
      EntityManager entidades, TransactionTemplate transacao, Clock relogio) {
    this.entidades = entidades;
    this.transacao = transacao;
    this.relogio = relogio;
  }

  @Override
  public String nome() {
    return "evidencias-de-denuncia";
  }

  @Override
  public Duration prazo() {
    return PRAZO;
  }

  @Override
  public int expirar(Instant limite) {
    return Lotes.apagarAteAcabar(
        () -> Objects.requireNonNull(transacao.execute(_ -> apagarLote(limite))));
  }

  @SuppressWarnings("unchecked")
  private int apagarLote(Instant limite) {
    entidades.flush();
    while (true) {
      List<UUID> denuncias =
          entidades
              .createNativeQuery(
                  """
                  select d.id from denuncia d
                  where d.situacao in ('CONFIRMADA','DESCARTADA') and d.resolvida_em < :limite
                    and exists (select 1 from evidencia_mensagem_conexao e where e.denuncia_id = d.id)
                  order by d.id limit 1000 for update of d
                  """,
                  UUID.class)
              .setParameter("limite", limite)
              .getResultList();
      if (denuncias.isEmpty()) {
        entidades.clear();
        return 0;
      }
      int apagadas =
          entidades
              .createNativeQuery(
                  """
                  delete from evidencia_mensagem_conexao e using denuncia d
                  where e.denuncia_id = d.id and d.id in (:ids)
                    and d.situacao in ('CONFIRMADA','DESCARTADA') and d.resolvida_em < :limite
                  """)
              .setParameter("ids", denuncias)
              .setParameter("limite", limite)
              .executeUpdate();
      if (apagadas > 0) {
        entidades.clear();
        return apagadas;
      }
      // Novo snapshot SQL se outro coletor apagou o lote enquanto esperávamos a denúncia.
    }
  }

  @Override
  public long tamanho() {
    return ((Number)
            entidades
                .createNativeQuery(
                    """
                    select count(*) from evidencia_mensagem_conexao e join denuncia d on d.id = e.denuncia_id
                    where d.situacao in ('CONFIRMADA','DESCARTADA') and d.resolvida_em < :limite
                    """)
                .setParameter("limite", relogio.instant().minus(PRAZO))
                .getSingleResult())
        .longValue();
  }
}
