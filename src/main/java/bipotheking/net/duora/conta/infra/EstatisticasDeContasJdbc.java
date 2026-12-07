package bipotheking.net.duora.conta.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.EstatisticasDeContas;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Agregação diária de cadastros concluídos sobre {@code conta} ({@code V4}). */
@Repository
class EstatisticasDeContasJdbc implements EstatisticasDeContas {

  private final JdbcClient jdbc;

  EstatisticasDeContasJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  @Transactional(readOnly = true)
  public int contasNovas(IntervaloDeDia dia, Set<ContaId> excluir) {
    Objects.requireNonNull(dia, "dia");
    Objects.requireNonNull(excluir, "excluir");
    UUID[] excluidos = excluir.stream().map(ContaId::valor).toArray(UUID[]::new);
    OffsetDateTime inicio = OffsetDateTime.ofInstant(dia.inicio(), ZoneOffset.UTC);
    OffsetDateTime fim = OffsetDateTime.ofInstant(dia.fim(), ZoneOffset.UTC);
    return Math.toIntExact(
        jdbc.sql(
                """
                select count(*)
                from conta
                where ativada_em is not null
                  and ativada_em >= :inicio
                  and ativada_em < :fim
                  and not (id = any(:excluir))
                """)
            .param("inicio", inicio)
            .param("fim", fim)
            .param("excluir", excluidos)
            .query(Long.class)
            .single());
  }
}
