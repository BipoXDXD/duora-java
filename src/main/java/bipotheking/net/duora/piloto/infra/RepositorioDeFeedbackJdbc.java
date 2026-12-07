package bipotheking.net.duora.piloto.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import bipotheking.net.duora.piloto.dominio.Comentario;
import bipotheking.net.duora.piloto.dominio.RepositorioDeFeedback;
import bipotheking.net.duora.piloto.dominio.RespostaDeFeedback;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Persistência JDBC do feedback pós-encontro ({@code V141}). */
@Repository
class RepositorioDeFeedbackJdbc implements RepositorioDeFeedback {

  private final JdbcClient jdbc;

  RepositorioDeFeedbackJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public boolean existe(UUID encontroId, ContaId conta) {
    return Boolean.TRUE.equals(
        jdbc.sql(
                """
                select exists (
                  select 1 from feedback_encontro
                  where encontro_id = :encontroId and conta_id = :contaId
                )
                """)
            .param("encontroId", encontroId)
            .param("contaId", conta.valor())
            .query(Boolean.class)
            .single());
  }

  @Override
  public boolean inserir(
      UUID encontroId,
      ContaId conta,
      RespostaDeFeedback resposta,
      Optional<Comentario> comentario,
      Instant criadoEm) {
    return jdbc.sql(
                """
                insert into feedback_encontro (encontro_id, conta_id, resposta, comentario, criado_em)
                values (:encontroId, :contaId, :resposta, :comentario, :criadoEm)
                on conflict (encontro_id, conta_id) do nothing
                """)
            .param("encontroId", encontroId)
            .param("contaId", conta.valor())
            .param("resposta", resposta.name())
            .param("comentario", comentario.map(Comentario::valor).orElse(null))
            .param("criadoEm", utc(criadoEm))
            .update()
        == 1;
  }

  @Override
  public Map<RespostaDeFeedback, Long> contarPorDia(IntervaloDeDia dia, Set<ContaId> excluir) {
    UUID[] excluidos = excluir.stream().map(ContaId::valor).toArray(UUID[]::new);
    Map<RespostaDeFeedback, Long> contagem = new EnumMap<>(RespostaDeFeedback.class);
    for (RespostaDeFeedback resposta : RespostaDeFeedback.values()) {
      contagem.put(resposta, 0L);
    }
    jdbc.sql(
            """
            select resposta, count(*) as total
            from feedback_encontro
            where criado_em >= :inicio
              and criado_em < :fim
              and not (conta_id = any(:excluir))
            group by resposta
            """)
        .param("inicio", utc(dia.inicio()))
        .param("fim", utc(dia.fim()))
        .param("excluir", excluidos)
        .query((rs, _) ->
            Map.entry(RespostaDeFeedback.valueOf(rs.getString("resposta")), rs.getLong("total")))
        .list()
        .forEach(entry -> contagem.put(entry.getKey(), entry.getValue()));
    return Map.copyOf(contagem);
  }

  @Override
  public int zerarComentariosLote(Instant limite, int tamanhoLote) {
    return jdbc.sql(
            """
            update feedback_encontro
            set comentario = null
            where (encontro_id, conta_id) in (
              select encontro_id, conta_id
              from feedback_encontro
              where comentario is not null
                and criado_em < :limite
              limit :lote
            )
            """)
        .param("limite", utc(limite))
        .param("lote", tamanhoLote)
        .update();
  }

  @Override
  public long contarComentariosVencidos(Instant limite) {
    return Objects.requireNonNull(
        jdbc.sql(
                """
                select count(*)
                from feedback_encontro
                where comentario is not null
                  and criado_em < :limite
                """)
            .param("limite", utc(limite))
            .query(Long.class)
            .single());
  }

  @Override
  public void apagarDaConta(ContaId conta) {
    jdbc.sql("delete from feedback_encontro where conta_id = :contaId")
        .param("contaId", conta.valor())
        .update();
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }
}
