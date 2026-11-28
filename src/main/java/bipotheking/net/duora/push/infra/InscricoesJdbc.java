package bipotheking.net.duora.push.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.push.InscricaoDePush;
import bipotheking.net.duora.push.InscritaSemAviso;
import bipotheking.net.duora.push.dominio.RepositorioDeInscricoes;
import java.net.URI;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class InscricoesJdbc implements RepositorioDeInscricoes {

  private static final String COLUNAS = "id, conta_id, endpoint, p256dh, auth";

  private final JdbcClient jdbc;

  InscricoesJdbc(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void gravar(InscricaoDePush inscricao, Instant agora) {
    jdbc.sql(
            """
            insert into push_inscricao
                (id, conta_id, endpoint, p256dh, auth, criada_em, atualizada_em)
            values (:id, :conta, :endpoint, :p256dh, :auth, :agora, :agora)
            on conflict (endpoint) do update set
                id = case when push_inscricao.conta_id = excluded.conta_id
                    then push_inscricao.id else excluded.id end,
                criada_em = case when push_inscricao.conta_id = excluded.conta_id
                    then push_inscricao.criada_em else excluded.criada_em end,
                ultimo_aviso_em = case when push_inscricao.conta_id = excluded.conta_id
                    then push_inscricao.ultimo_aviso_em end,
                conta_id = excluded.conta_id,
                p256dh = excluded.p256dh,
                auth = excluded.auth,
                atualizada_em = excluded.atualizada_em
            """)
        .param("id", inscricao.id())
        .param("conta", inscricao.conta().valor())
        .param("endpoint", inscricao.endpoint().toString())
        .param("p256dh", inscricao.p256dh())
        .param("auth", inscricao.auth())
        .param("agora", utc(agora))
        .update();
  }

  @Override
  public void manterAsMaisRecentes(ContaId conta, int maximo) {
    jdbc.sql(
            """
            delete from push_inscricao where id in (
                select id from push_inscricao where conta_id = :conta
                order by atualizada_em desc, id desc
                offset :maximo)
            """)
        .param("conta", conta.valor())
        .param("maximo", maximo)
        .update();
  }

  @Override
  public void remover(ContaId conta, String endpoint) {
    jdbc.sql("delete from push_inscricao where conta_id = :conta and endpoint = :endpoint")
        .param("conta", conta.valor())
        .param("endpoint", endpoint)
        .update();
  }

  @Override
  public Optional<InscricaoDePush> porId(UUID id) {
    return jdbc.sql("select " + COLUNAS + " from push_inscricao where id = :id")
        .param("id", id)
        .query(InscricoesJdbc::inscricao)
        .optional();
  }

  @Override
  public List<InscricaoDePush> daConta(ContaId conta) {
    return jdbc.sql(
            "select " + COLUNAS + " from push_inscricao where conta_id = :conta order by id")
        .param("conta", conta.valor())
        .query(InscricoesJdbc::inscricao)
        .list();
  }

  @Override
  public void apagar(UUID id) {
    jdbc.sql("delete from push_inscricao where id = :id").param("id", id).update();
  }

  @Override
  public void apagarDaConta(ContaId conta) {
    jdbc.sql("delete from push_inscricao where conta_id = :conta")
        .param("conta", conta.valor())
        .update();
  }

  @Override
  public void marcarAviso(ContaId conta, Instant agora) {
    jdbc.sql("update push_inscricao set ultimo_aviso_em = :agora where conta_id = :conta")
        .param("agora", utc(agora))
        .param("conta", conta.valor())
        .update();
  }

  @Override
  public List<InscritaSemAviso> semAvisoDesde(
      Instant desde, @Nullable InscritaSemAviso depoisDe, int maximo) {
    String cursor;
    if (depoisDe == null) {
      cursor = "true";
    } else if (depoisDe.ultimoAviso() == null) {
      cursor = "(ultimo is null and conta_id > :conta) or ultimo is not null";
    } else {
      cursor = "ultimo > :ultimo or (ultimo = :ultimo and conta_id > :conta)";
    }
    var consulta =
        jdbc.sql(
                """
                with ultimos as (
                    select conta_id, max(ultimo_aviso_em) as ultimo
                    from push_inscricao
                    group by conta_id)
                select conta_id, ultimo from ultimos
                where (ultimo is null or ultimo < :desde) and (%s)
                order by ultimo nulls first, conta_id
                limit :maximo
                """
                    .formatted(cursor))
            .param("desde", utc(desde))
            .param("maximo", maximo);
    if (depoisDe != null) {
      consulta = consulta.param("conta", depoisDe.conta().valor());
      Instant ultimo = depoisDe.ultimoAviso();
      if (ultimo != null) {
        consulta = consulta.param("ultimo", utc(ultimo));
      }
    }
    return consulta
        .query((rs, linha) -> {
          OffsetDateTime ultimo = rs.getObject("ultimo", OffsetDateTime.class);
          return new InscritaSemAviso(
              new ContaId(rs.getObject("conta_id", UUID.class)),
              ultimo == null ? null : ultimo.toInstant());
        })
        .list();
  }

  private static InscricaoDePush inscricao(ResultSet rs, int linha) throws SQLException {
    return new InscricaoDePush(
        rs.getObject("id", UUID.class),
        new ContaId(rs.getObject("conta_id", UUID.class)),
        URI.create(rs.getString("endpoint")),
        rs.getString("p256dh"),
        rs.getString("auth"));
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }
}
