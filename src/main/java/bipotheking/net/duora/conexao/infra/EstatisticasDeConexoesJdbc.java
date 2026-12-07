package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.ContagemDeConexoes;
import bipotheking.net.duora.conexao.EstatisticasDeConexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Agregações diárias sobre {@code decisao_encontro}, {@code conexao} e {@code mensagem_conexao}.
 */
@Repository
class EstatisticasDeConexoesJdbc implements EstatisticasDeConexoes {

  private static final String SQL_DECISOES_COMPLETAS =
      """
      select count(*)
      from (
        select encontro_id
        from decisao_encontro
        group by encontro_id
        having count(*) = 2
           and max(respondida_em) >= :inicio
           and max(respondida_em) < :fim
           and bool_and(not (conta_id = any(:excluir)))
      ) completas
      """;

  private static final String SQL_CONEXOES_E_CONVERSAS =
      """
      select
        count(*) as sim_mutuo,
        count(*) filter (
          where exists (
            select 1 from mensagem_conexao m1
            where m1.conexao_id = c.id
              and m1.autor = c.conta_menor
              and m1.criada_em <= c.criada_em + interval '7 days'
          )
            and exists (
              select 1 from mensagem_conexao m2
              where m2.conexao_id = c.id
                and m2.autor = c.conta_maior
                and m2.criada_em <= c.criada_em + interval '7 days'
            )
        ) as conversas_iniciadas
      from conexao c
      where c.criada_em >= :inicio
        and c.criada_em < :fim
        and not (c.conta_menor = any(:excluir))
        and not (c.conta_maior = any(:excluir))
      """;

  private final JdbcClient jdbc;

  EstatisticasDeConexoesJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  @Transactional(readOnly = true)
  public ContagemDeConexoes contar(IntervaloDeDia dia, Set<ContaId> excluir) {
    Objects.requireNonNull(dia, "dia");
    Objects.requireNonNull(excluir, "excluir");
    UUID[] excluidos = excluir.stream().map(ContaId::valor).toArray(UUID[]::new);
    OffsetDateTime inicio = OffsetDateTime.ofInstant(dia.inicio(), ZoneOffset.UTC);
    OffsetDateTime fim = OffsetDateTime.ofInstant(dia.fim(), ZoneOffset.UTC);

    int decisoesCompletas =
        Math.toIntExact(
            jdbc.sql(SQL_DECISOES_COMPLETAS)
                .param("inicio", inicio)
                .param("fim", fim)
                .param("excluir", excluidos)
                .query(Long.class)
                .single());

    ConexoesEConversas conexoes =
        jdbc.sql(SQL_CONEXOES_E_CONVERSAS)
            .param("inicio", inicio)
            .param("fim", fim)
            .param("excluir", excluidos)
            .query((rs, _) ->
                new ConexoesEConversas(rs.getInt("sim_mutuo"), rs.getInt("conversas_iniciadas")))
            .single();

    return new ContagemDeConexoes(
        decisoesCompletas, conexoes.simMutuo(), conexoes.conversasIniciadas());
  }

  private record ConexoesEConversas(int simMutuo, int conversasIniciadas) {}
}
