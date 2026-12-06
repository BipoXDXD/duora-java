package bipotheking.net.duora.conta.infra;

import bipotheking.net.duora.conta.DenunciaPublicaPendente;
import bipotheking.net.duora.conta.dominio.DenunciaPublica;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.RepositorioDeDenunciasPublicas;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Denúncias públicas no Postgres; a situação nasce {@code PENDENTE} pelo padrão da coluna. */
@Component
class DenunciasPublicasJdbc implements RepositorioDeDenunciasPublicas {

  private final JdbcClient jdbc;

  DenunciasPublicasJdbc(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void gravar(UUID id, DenunciaPublica denuncia, Instant criadaEm) {
    @Nullable Email emailContato = denuncia.emailContato();
    jdbc.sql(
            """
            insert into denuncia_publica
                (id, motivo, descricao, referencia, email_contato, criada_em)
            values (:id, :motivo, :descricao, :referencia, :emailContato, :criadaEm)
            """)
        .param("id", id)
        .param("motivo", denuncia.motivo().name())
        .param("descricao", denuncia.descricao())
        .param("referencia", denuncia.referencia())
        .param("emailContato", emailContato == null ? null : emailContato.valor())
        .param("criadaEm", OffsetDateTime.ofInstant(criadaEm, ZoneOffset.UTC))
        .update();
  }

  @Override
  public List<DenunciaPublicaPendente> pendentes(int offset, int limite) {
    return jdbc.sql(
            """
            select id, motivo, descricao, referencia, email_contato, criada_em
            from denuncia_publica
            where situacao = 'PENDENTE'
            order by criada_em asc, id asc
            limit :limite offset :offset
            """)
        .param("limite", limite)
        .param("offset", offset)
        .query((rs, _) ->
            new DenunciaPublicaPendente(
                rs.getObject("id", UUID.class),
                rs.getString("motivo"),
                rs.getString("descricao"),
                rs.getString("referencia"),
                rs.getString("email_contato"),
                rs.getObject("criada_em", OffsetDateTime.class).toInstant()))
        .list();
  }

  @Override
  public boolean resolver(UUID id, Instant resolvidaEm) {
    return jdbc.sql(
                """
                update denuncia_publica
                set situacao = 'RESOLVIDA', resolvida_em = :em
                where id = :id and situacao = 'PENDENTE'
                """)
            .param("id", id)
            .param("em", OffsetDateTime.ofInstant(resolvidaEm, ZoneOffset.UTC))
            .update()
        == 1;
  }

  @Override
  public boolean existe(UUID id) {
    return Boolean.TRUE.equals(
        jdbc.sql("select exists (select 1 from denuncia_publica where id = :id)")
            .param("id", id)
            .query(Boolean.class)
            .single());
  }

  @Override
  public long contarPendentes() {
    return jdbc.sql("select count(*) from denuncia_publica where situacao = 'PENDENTE'")
        .query(Long.class)
        .single();
  }

  @Override
  public Optional<Instant> maisAntigaPendente() {
    return jdbc.sql("select min(criada_em) from denuncia_publica where situacao = 'PENDENTE'")
        .query((rs, _) -> {
          OffsetDateTime ts = rs.getObject(1, OffsetDateTime.class);
          return ts == null ? null : ts.toInstant();
        })
        .optional()
        .flatMap(Optional::ofNullable);
  }
}
