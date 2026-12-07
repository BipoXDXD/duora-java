package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.dominio.DecisaoDeRecurso;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeRecursos;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Persistência JDBC da tabela {@code recurso} ({@code V124}, {@code V126}). */
@Repository
class RepositorioDeRecursosJdbc implements RepositorioDeRecursos {

  private static final String CONTA_EXCLUIDA = "Conta excluída";

  private final JdbcClient jdbc;

  RepositorioDeRecursosJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public boolean inserirSeAusente(UUID id, ContaId contaId, byte[] tokenHash, Instant expiraEm) {
    return jdbc.sql(
                """
                insert into recurso (id, conta_id, token_hash, token_expira_em)
                values (:id, :contaId, :tokenHash, :expiraEm)
                on conflict (conta_id) where decisao is distinct from 'REVERTIDA' do nothing
                """)
            .param("id", id)
            .param("contaId", contaId.valor())
            .param("tokenHash", tokenHash)
            .param("expiraEm", utc(expiraEm))
            .update()
        == 1;
  }

  @Override
  public Optional<String> emailDaConta(ContaId contaId) {
    return jdbc.sql("select email from conta where id = :id")
        .param("id", contaId.valor())
        .query((rs, _) -> rs.getString("email"))
        .optional()
        .filter(email -> !email.isBlank());
  }

  @Override
  public boolean registrarEnvio(byte[] tokenHash, String texto, Instant agora) {
    return jdbc.sql(
                """
                update recurso
                set texto = :texto,
                    enviado_em = :agora
                where token_hash = :tokenHash
                  and enviado_em is null
                  and token_expira_em > :agora
                  and decisao is null
                """)
            .param("texto", texto)
            .param("agora", utc(agora))
            .param("tokenHash", tokenHash)
            .update()
        == 1;
  }

  @Override
  public List<LinhaDeRecursoPendente> pendentes(int offset, int limite) {
    return jdbc.sql(
            """
            select r.id,
                   r.conta_id,
                   case when c.estado = 'EXCLUIDA' then null else p.apelido end as apelido,
                   r.texto,
                   b.motivo as motivo_banimento,
                   d.motivo as motivo_denuncia,
                   b.denuncia_id,
                   b.banida_em,
                   r.enviado_em
            from recurso r
            join banimento b on b.conta_id = r.conta_id
            join conta c on c.id = r.conta_id
            left join perfil p on p.conta_id = r.conta_id
            left join denuncia d on d.id = b.denuncia_id
            where r.enviado_em is not null
              and r.decisao is null
            order by r.enviado_em asc, r.id asc
            limit :limite offset :offset
            """)
        .param("limite", limite)
        .param("offset", offset)
        .query(RepositorioDeRecursosJdbc::linhaPendente)
        .list();
  }

  @Override
  public Optional<RecursoParaDecisao> buscarParaDecisao(UUID recursoId) {
    return jdbc.sql(
            """
            select r.id, r.conta_id, r.enviado_em, r.decisao, b.banida_em
            from recurso r
            join banimento b on b.conta_id = r.conta_id
            where r.id = :id
            """)
        .param("id", recursoId)
        .query((rs, _) -> {
          OffsetDateTime enviado = rs.getObject("enviado_em", OffsetDateTime.class);
          String decisao = rs.getString("decisao");
          return new RecursoParaDecisao(
              rs.getObject("id", UUID.class),
              new ContaId(rs.getObject("conta_id", UUID.class)),
              enviado == null ? null : enviado.toInstant(),
              decisao == null ? null : DecisaoDeRecurso.valueOf(decisao),
              rs.getObject("banida_em", OffsetDateTime.class).toInstant());
        })
        .optional();
  }

  @Override
  public boolean decidir(UUID recursoId, DecisaoDeRecurso decisao, ContaId admin, Instant agora) {
    return jdbc.sql(
                """
                update recurso
                set decisao = :decisao,
                    decidido_em = :agora,
                    decidido_por = :admin
                where id = :id
                  and enviado_em is not null
                  and decisao is null
                """)
            .param("decisao", decisao.name())
            .param("agora", utc(agora))
            .param("admin", admin.valor())
            .param("id", recursoId)
            .update()
        == 1;
  }

  private static LinhaDeRecursoPendente linhaPendente(ResultSet rs, int numero)
      throws SQLException {
    @Nullable String apelido = rs.getString("apelido");
    @Nullable String motivoDenuncia = rs.getString("motivo_denuncia");
    return new LinhaDeRecursoPendente(
        rs.getObject("id", UUID.class),
        new ContaId(rs.getObject("conta_id", UUID.class)),
        apelido == null || apelido.isBlank() ? CONTA_EXCLUIDA : apelido,
        rs.getString("texto"),
        MotivoBanimento.valueOf(rs.getString("motivo_banimento")),
        motivoDenuncia == null ? null : MotivoDenuncia.valueOf(motivoDenuncia),
        rs.getObject("denuncia_id", UUID.class),
        rs.getObject("banida_em", OffsetDateTime.class).toInstant(),
        rs.getObject("enviado_em", OffsetDateTime.class).toInstant());
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }
}
