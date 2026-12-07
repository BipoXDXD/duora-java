package bipotheking.net.duora.encontro.persistencia;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.ContagemDeEncontros;
import bipotheking.net.duora.encontro.EstatisticasDeEncontros;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Agregações diárias sobre {@code encontro} e {@code participante_encontro} ({@code V80}). */
@Repository
class EstatisticasDeEncontrosJdbc implements EstatisticasDeEncontros {

  private static final String SQL_INICIADOS =
      """
      with encontros_iniciados as (
        select e.id,
               e.origem,
               coalesce(
                 (e.estado->'faseNativa'->>'iniciadoEm')::timestamptz,
                 max(p.chegou_em),
                 e.aberto_em
               ) as iniciado_em
        from encontro e
        left join participante_encontro p on p.encontro_id = e.id
        where not exists (
          select 1 from participante_encontro px
          where px.encontro_id = e.id and px.conta_id = any(:excluir)
        )
          and not (
            jsonb_typeof(e.estado->'participantes') = 'array'
            and exists (
              select 1 from jsonb_array_elements(e.estado->'participantes') jp
              where (jp->>'conta')::uuid = any(:excluir)
            )
          )
        group by e.id, e.origem, e.estado, e.motivo, e.aberto_em
        having count(*) filter (where p.chegou_em is not null) >= 2
            or (e.estado->'faseNativa'->>'iniciadoEm') is not null
            or (e.estado->'jogo'->>'fase') in ('MONTANDO', 'REVELADO')
            or e.motivo in ('TEMPO_ESGOTADO', 'ACORDO')
      )
      select
        count(*) filter (where origem = 'PUBLICO' and iniciado_em >= :inicio and iniciado_em < :fim) as publicos,
        count(*) filter (where origem = 'PRIVADO' and iniciado_em >= :inicio and iniciado_em < :fim) as privados
      from encontros_iniciados
      """;

  private static final String SQL_CONCLUIDOS =
      """
      select count(*)
      from encontro e
      where e.encerrado_em >= :inicio
        and e.encerrado_em < :fim
        and (
          (e.estado->'jogo'->>'fase') = 'REVELADO'
          or e.motivo in ('TEMPO_ESGOTADO', 'ACORDO')
        )
        and not exists (
          select 1 from participante_encontro px
          where px.encontro_id = e.id and px.conta_id = any(:excluir)
        )
        and not (
          jsonb_typeof(e.estado->'participantes') = 'array'
          and exists (
            select 1 from jsonb_array_elements(e.estado->'participantes') jp
            where (jp->>'conta')::uuid = any(:excluir)
          )
        )
      """;

  private static final String SQL_ESTREIAS_E_RETORNOS =
      """
      with encontros_iniciados as (
        select e.id,
               coalesce(
                 (e.estado->'faseNativa'->>'iniciadoEm')::timestamptz,
                 max(p.chegou_em),
                 e.aberto_em
               ) as iniciado_em
        from encontro e
        join participante_encontro p on p.encontro_id = e.id
        where not exists (
          select 1 from participante_encontro px
          where px.encontro_id = e.id and px.conta_id = any(:excluir)
        )
          and not (
            jsonb_typeof(e.estado->'participantes') = 'array'
            and exists (
              select 1 from jsonb_array_elements(e.estado->'participantes') jp
              where (jp->>'conta')::uuid = any(:excluir)
            )
          )
        group by e.id, e.estado, e.motivo, e.aberto_em
        having count(*) filter (where p.chegou_em is not null) >= 2
            or (e.estado->'faseNativa'->>'iniciadoEm') is not null
            or (e.estado->'jogo'->>'fase') in ('MONTANDO', 'REVELADO')
            or e.motivo in ('TEMPO_ESGOTADO', 'ACORDO')
      ),
      participacoes as (
        select p.conta_id, ei.id as encontro_id, ei.iniciado_em
        from encontros_iniciados ei
        join participante_encontro p on p.encontro_id = ei.id
        where not (p.conta_id = any(:excluir))
      ),
      estreias as (
        select conta_id, min(iniciado_em) as primeiro_em
        from participacoes
        group by conta_id
        having min(iniciado_em) >= :inicio and min(iniciado_em) < :fim
      )
      select
        count(*) as estreantes,
        count(*) filter (
          where exists (
            select 1 from participacoes ret
            where ret.conta_id = e.conta_id
              and ret.iniciado_em > e.primeiro_em
              and ret.iniciado_em <= e.primeiro_em + interval '14 days'
          )
        ) as retornaram14d
      from estreias e
      """;

  private final JdbcClient jdbc;

  EstatisticasDeEncontrosJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  @Transactional(readOnly = true)
  public ContagemDeEncontros contar(IntervaloDeDia dia, Set<ContaId> excluir) {
    Objects.requireNonNull(dia, "dia");
    Objects.requireNonNull(excluir, "excluir");
    UUID[] excluidos = excluir.stream().map(ContaId::valor).toArray(UUID[]::new);
    OffsetDateTime inicio = OffsetDateTime.ofInstant(dia.inicio(), ZoneOffset.UTC);
    OffsetDateTime fim = OffsetDateTime.ofInstant(dia.fim(), ZoneOffset.UTC);

    Iniciados iniciados =
        jdbc.sql(SQL_INICIADOS)
            .param("excluir", excluidos)
            .param("inicio", inicio)
            .param("fim", fim)
            .query((rs, _) -> new Iniciados(rs.getInt("publicos"), rs.getInt("privados")))
            .single();

    int concluidos =
        Math.toIntExact(
            jdbc.sql(SQL_CONCLUIDOS)
                .param("excluir", excluidos)
                .param("inicio", inicio)
                .param("fim", fim)
                .query(Long.class)
                .single());

    EstreiasERetornos estreias =
        jdbc.sql(SQL_ESTREIAS_E_RETORNOS)
            .param("excluir", excluidos)
            .param("inicio", inicio)
            .param("fim", fim)
            .query((rs, _) ->
                new EstreiasERetornos(rs.getInt("estreantes"), rs.getInt("retornaram14d")))
            .single();

    return new ContagemDeEncontros(
        iniciados.publicos(),
        iniciados.privados(),
        concluidos,
        estreias.estreantes(),
        estreias.retornaram14d());
  }

  private record Iniciados(int publicos, int privados) {}

  private record EstreiasERetornos(int estreantes, int retornaram14d) {}
}
