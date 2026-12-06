package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.dominio.OrigemCasoAbuso;
import bipotheking.net.duora.moderacao.dominio.RepositorioDeCasosAbuso;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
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

/** Persistência JDBC da tabela {@code caso_abuso_infantil} ({@code V125}). */
@Repository
class RepositorioDeCasosAbusoJdbc implements RepositorioDeCasosAbuso {

  private static final String COLUNAS =
      """
      id, imagem_id, origem, conta_suspeita, denuncia_id, categoria_armazem,
      protocolo, reportado_em, material_apagado_em, criado_em
      """;

  private final JdbcClient jdbc;

  RepositorioDeCasosAbusoJdbc(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public void travarImagem(UUID imagemId) {
    jdbc.sql("select pg_advisory_xact_lock(hashtext('caso_abuso:' || cast(:imagemId as text)))")
        .param("imagemId", imagemId)
        .query((rs, _) -> Boolean.TRUE)
        .single();
  }

  @Override
  public Optional<UUID> idPorImagem(UUID imagemId) {
    return jdbc.sql(
            """
            select id from caso_abuso_infantil
            where imagem_id = :imagemId
            order by criado_em desc, id desc
            limit 1
            """)
        .param("imagemId", imagemId)
        .query((rs, _) -> rs.getObject("id", UUID.class))
        .optional();
  }

  @Override
  public void inserir(
      UUID id,
      UUID imagemId,
      OrigemCasoAbuso origem,
      @Nullable ContaId contaSuspeita,
      @Nullable UUID denunciaId,
      String categoriaArmazem,
      Instant criadoEm,
      ContaId criadoPor) {
    jdbc.sql(
            """
            insert into caso_abuso_infantil (
                id, imagem_id, origem, conta_suspeita, denuncia_id, categoria_armazem,
                criado_em, criado_por
            )
            values (
                :id, :imagemId, :origem, :contaSuspeita, :denunciaId, :categoriaArmazem,
                :criadoEm, :criadoPor
            )
            """)
        .param("id", id)
        .param("imagemId", imagemId)
        .param("origem", origem.name())
        .param("contaSuspeita", contaSuspeita == null ? null : contaSuspeita.valor(), Types.OTHER)
        .param("denunciaId", denunciaId, Types.OTHER)
        .param("categoriaArmazem", categoriaArmazem)
        .param("criadoEm", utc(criadoEm))
        .param("criadoPor", criadoPor.valor())
        .update();
  }

  @Override
  public Optional<CasoDeAbusoRegistro> porId(UUID id) {
    return jdbc.sql("select " + COLUNAS + " from caso_abuso_infantil where id = :id")
        .param("id", id)
        .query(RepositorioDeCasosAbusoJdbc::registro)
        .optional();
  }

  @Override
  public boolean registrarReporte(UUID id, String protocolo, ContaId admin, Instant agora) {
    return jdbc.sql(
                """
                update caso_abuso_infantil
                set protocolo = :protocolo,
                    reportado_em = :agora,
                    reportado_por = :admin
                where id = :id
                """)
            .param("protocolo", protocolo)
            .param("agora", utc(agora))
            .param("admin", admin.valor())
            .param("id", id)
            .update()
        == 1;
  }

  @Override
  public boolean marcarMaterialApagado(UUID id, ContaId admin, Instant agora) {
    return jdbc.sql(
                """
                update caso_abuso_infantil
                set material_apagado_em = :agora,
                    material_apagado_por = :admin
                where id = :id
                  and reportado_em is not null
                  and material_apagado_em is null
                """)
            .param("agora", utc(agora))
            .param("admin", admin.valor())
            .param("id", id)
            .update()
        == 1;
  }

  @Override
  public List<CasoDeAbusoRegistro> pendentes(int offset, int limite) {
    return jdbc.sql(
            "select "
                + COLUNAS
                + """
                 from caso_abuso_infantil
                where reportado_em is null
                   or material_apagado_em is null
                order by criado_em asc, id asc
                limit :limite offset :offset
                """)
        .param("limite", limite)
        .param("offset", offset)
        .query(RepositorioDeCasosAbusoJdbc::registro)
        .list();
  }

  @Override
  public Optional<String> apelidoDaConta(ContaId contaId) {
    return jdbc.sql(
            """
            select case when c.estado = 'EXCLUIDA' then null else p.apelido end as apelido
            from conta c
            left join perfil p on p.conta_id = c.id
            where c.id = :id
            """)
        .param("id", contaId.valor())
        .query((rs, _) -> rs.getString("apelido"))
        .optional()
        .filter(apelido -> !apelido.isBlank());
  }

  private static CasoDeAbusoRegistro registro(ResultSet rs, int numero) throws SQLException {
    UUID contaSuspeita = rs.getObject("conta_suspeita", UUID.class);
    return new CasoDeAbusoRegistro(
        rs.getObject("id", UUID.class),
        rs.getObject("imagem_id", UUID.class),
        OrigemCasoAbuso.valueOf(rs.getString("origem")),
        contaSuspeita == null ? null : new ContaId(contaSuspeita),
        rs.getObject("denuncia_id", UUID.class),
        rs.getString("categoria_armazem"),
        rs.getString("protocolo"),
        instante(rs.getObject("reportado_em", OffsetDateTime.class)),
        instante(rs.getObject("material_apagado_em", OffsetDateTime.class)),
        rs.getObject("criado_em", OffsetDateTime.class).toInstant());
  }

  private static @Nullable Instant instante(@Nullable OffsetDateTime valor) {
    return valor == null ? null : valor.toInstant();
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }
}
