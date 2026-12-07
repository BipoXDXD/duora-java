package bipotheking.net.duora.sala.infra;

import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.sala.EsperaAtualDaFila;
import bipotheking.net.duora.sala.EstatisticasDaFila;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leituras agregadas de {@code fila_espera} ({@code V53}) e {@code espera_concluida} ({@code V55}).
 */
@Repository
class EstatisticasDaFilaJdbc implements EstatisticasDaFila {

  private final JdbcClient jdbc;

  EstatisticasDaFilaJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  @Transactional(readOnly = true)
  public EsperaAtualDaFila agora() {
    return jdbc.sql(
            """
            select count(*) as aguardando_vaga,
                   min(entrou_em) as mais_longa
            from fila_espera
            where encontro_id is null
              and not de_teste
            """)
        .query((rs, _) -> {
          OffsetDateTime maisLonga = rs.getObject("mais_longa", OffsetDateTime.class);
          return new EsperaAtualDaFila(
              rs.getInt("aguardando_vaga"),
              Optional.ofNullable(maisLonga).map(OffsetDateTime::toInstant));
        })
        .single();
  }

  @Override
  @Transactional(readOnly = true)
  public long esperaMaximaPorVagaSegundos(IntervaloDeDia dia) {
    Objects.requireNonNull(dia, "dia");
    OffsetDateTime inicio = OffsetDateTime.ofInstant(dia.inicio(), ZoneOffset.UTC);
    OffsetDateTime fim = OffsetDateTime.ofInstant(dia.fim(), ZoneOffset.UTC);
    return Objects.requireNonNull(
        jdbc.sql(
                """
                select coalesce(max(floor(extract(epoch from (saiu_em - entrou_em))))::bigint, 0)
                from espera_concluida
                where saiu_em >= :inicio
                  and saiu_em < :fim
                """)
            .param("inicio", inicio)
            .param("fim", fim)
            .query(Long.class)
            .single());
  }
}
