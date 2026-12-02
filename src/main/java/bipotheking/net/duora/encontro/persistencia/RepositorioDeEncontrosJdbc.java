package bipotheking.net.duora.encontro.persistencia;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.ConflitoDePersistencia;
import bipotheking.net.duora.encontro.EncontroGravado;
import bipotheking.net.duora.encontro.RepositorioDeEncontros;
import bipotheking.net.duora.encontro.RetratoGravado;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.sala.CodigoSala;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Persistência V80 em PostgreSQL: jsonb + versão otimista + unicidade ativa por conta. */
@Component
public class RepositorioDeEncontrosJdbc implements RepositorioDeEncontros {
  private static final String INDICE_CONTA_ATIVA = "um_encontro_ativo_por_conta";
  private static final String COLUNAS =
      """
      select id, origem, cenario_id, convite_resumo, versao, estado::text as estado,
             aberto_em, termina_em, encerrado_em, motivo
      from encontro
      """;

  private final JdbcClient jdbc;
  private final RetratoJson codec;

  public RepositorioDeEncontrosJdbc(JdbcClient jdbc, RetratoJson codec) {
    this.jdbc = Objects.requireNonNull(jdbc);
    this.codec = Objects.requireNonNull(codec);
  }

  @Override
  public void inserir(
      String id,
      Origem origem,
      String cenarioId,
      Optional<String> conviteResumo,
      RetratoGravado retrato) {
    inserir(id, origem, cenarioId, conviteResumo, retrato, agoraSql(), Optional.empty());
  }

  @Override
  public void inserir(
      String id,
      Origem origem,
      String cenarioId,
      Optional<String> conviteResumo,
      RetratoGravado retrato,
      Instant abertoEm,
      Optional<Instant> terminaEm) {
    exigirTransacao();
    UUID encontroId = uuid(id);
    Objects.requireNonNull(origem);
    Objects.requireNonNull(cenarioId);
    Objects.requireNonNull(conviteResumo);
    Objects.requireNonNull(abertoEm);
    Objects.requireNonNull(terminaEm);
    String estado = codec.escrever(retrato);
    jdbc.sql(
            """
            insert into encontro (id, origem, cenario_id, convite_resumo, versao, estado, aberto_em,
                                  termina_em, encerrado_em, motivo)
            values (:id, :origem, :cenario, :resumo, 0, cast(:estado as jsonb), :aberto,
                    :termina, null, null)
            """)
        .param("id", encontroId)
        .param("origem", origem.name())
        .param("cenario", cenarioId)
        .param("resumo", conviteResumo.orElse(null))
        .param("estado", estado)
        .param("aberto", utc(abertoEm))
        .param("termina", utc(terminaEm.orElse(null)))
        .update();
    retrato.participantes().values().stream()
        .sorted(Comparator.comparing(RetratoGravado.ParticipanteGravado::assento))
        .forEach(pessoa -> inserirParticipante(encontroId, pessoa.conta(), pessoa.assento()));
  }

  @Override
  public void salvar(String id, long versaoLida, RetratoGravado novo) {
    exigirTransacao();
    UUID encontroId = uuid(id);
    String estado = codec.escrever(novo);
    int linhas =
        jdbc.sql(
                """
                update encontro
                set estado = cast(:estado as jsonb),
                    versao = versao + 1
                where id = :id and versao = :versao and encerrado_em is null
                """)
            .param("estado", estado)
            .param("id", encontroId)
            .param("versao", versaoLida)
            .update();
    if (linhas == 0) {
      throw new ConflitoDePersistencia();
    }
  }

  @Override
  public void aceitarConvidado(
      String id, long versaoLida, RetratoGravado novo, ContaId convidado, Instant terminaEm) {
    exigirTransacao();
    UUID encontroId = uuid(id);
    Objects.requireNonNull(convidado);
    Objects.requireNonNull(terminaEm);
    String estado = codec.escrever(novo);
    int linhas =
        jdbc.sql(
                """
                update encontro
                set estado = cast(:estado as jsonb),
                    convite_resumo = null,
                    termina_em = :termina,
                    versao = versao + 1
                where id = :id and versao = :versao and encerrado_em is null
                """)
            .param("estado", estado)
            .param("termina", utc(terminaEm))
            .param("id", encontroId)
            .param("versao", versaoLida)
            .update();
    if (linhas == 0) {
      throw new ConflitoDePersistencia();
    }
    inserirParticipante(encontroId, convidado, Assento.B);
  }

  @Override
  public void encerrar(
      String id, long versaoLida, RetratoGravado novo, Instant encerradoEm, String motivo) {
    exigirTransacao();
    UUID encontroId = uuid(id);
    Objects.requireNonNull(encerradoEm);
    Objects.requireNonNull(motivo);
    String estado = codec.escrever(novo);
    int linhas =
        jdbc.sql(
                """
                update encontro
                set estado = cast(:estado as jsonb),
                    convite_resumo = null,
                    encerrado_em = :encerrado,
                    motivo = :motivo,
                    versao = versao + 1
                where id = :id and versao = :versao and encerrado_em is null
                """)
            .param("estado", estado)
            .param("encerrado", utc(encerradoEm))
            .param("motivo", motivo)
            .param("id", encontroId)
            .param("versao", versaoLida)
            .update();
    if (linhas == 0) {
      throw new ConflitoDePersistencia();
    }
    sairTodos(id);
  }

  @Override
  public void entrar(String id, ContaId conta, Assento assento) {
    exigirTransacao();
    UUID encontroId = uuid(id);
    Objects.requireNonNull(conta);
    Objects.requireNonNull(assento);
    inserirParticipante(encontroId, conta, assento);
  }

  @Override
  public void sairTodos(String id) {
    exigirTransacao();
    UUID encontroId = uuid(id);
    jdbc.sql("update participante_encontro set ativo = false where encontro_id = :id and ativo")
        .param("id", encontroId)
        .update();
  }

  @Override
  public void apagarParticipacaoDaConta(ContaId conta) {
    exigirTransacao();
    Objects.requireNonNull(conta);
    jdbc.sql("delete from participante_encontro where conta_id = :conta")
        .param("conta", conta.valor())
        .update();
  }

  @Override
  public List<EncontroGravado> abertos() {
    return jdbc.sql(COLUNAS + " where encerrado_em is null order by aberto_em, id")
        .query(this::ler)
        .list();
  }

  @Override
  public Optional<EncontroGravado> porId(String id) {
    UUID encontroId = uuidOpcional(id);
    if (encontroId == null) {
      return Optional.empty();
    }
    return jdbc.sql(COLUNAS + " where id = :id")
        .param("id", encontroId)
        .query(this::ler)
        .optional();
  }

  @Override
  public Optional<EncontroGravado> ativoDe(ContaId conta) {
    Objects.requireNonNull(conta);
    return jdbc.sql(
            """
            select e.id, e.origem, e.cenario_id, e.convite_resumo, e.versao,
                   e.estado::text as estado, e.aberto_em, e.termina_em, e.encerrado_em, e.motivo
            from encontro e
            join participante_encontro p on p.encontro_id = e.id
            where p.conta_id = :conta and p.ativo and e.encerrado_em is null
            """)
        .param("conta", conta.valor())
        .query(this::ler)
        .optional();
  }

  @Override
  public Optional<EncontroGravado> porConvite(String conviteResumo) {
    Objects.requireNonNull(conviteResumo);
    return jdbc.sql(COLUNAS + " where convite_resumo = :resumo and encerrado_em is null")
        .param("resumo", conviteResumo)
        .query(this::ler)
        .optional();
  }

  @Override
  public List<EncontroGravado> abertosDaConta(ContaId conta) {
    Objects.requireNonNull(conta);
    return jdbc.sql(
            """
            select e.id, e.origem, e.cenario_id, e.convite_resumo, e.versao,
                   e.estado::text as estado, e.aberto_em, e.termina_em, e.encerrado_em, e.motivo
            from encontro e
            join participante_encontro p on p.encontro_id = e.id
            where p.conta_id = :conta and e.encerrado_em is null
            order by e.aberto_em, e.id
            """)
        .param("conta", conta.valor())
        .query(this::ler)
        .list();
  }

  private void inserirParticipante(UUID encontroId, ContaId conta, Assento assento) {
    try {
      jdbc.sql(
              """
              insert into participante_encontro (encontro_id, conta_id, assento, ativo)
              values (:id, :conta, :assento, true)
              """)
          .param("id", encontroId)
          .param("conta", conta.valor())
          .param("assento", assento.name())
          .update();
    } catch (DuplicateKeyException duplicata) {
      if (violouIndiceContaAtiva(duplicata)) {
        throw CodigoSala.JA_EM_ENCONTRO.erro();
      }
      throw duplicata;
    }
  }

  private EncontroGravado ler(ResultSet rs, int linha) throws SQLException {
    String cenarioId = rs.getString("cenario_id");
    RetratoGravado retrato = codec.ler(rs.getString("estado"), cenarioId);
    return new EncontroGravado(
        rs.getObject("id", UUID.class).toString(),
        Origem.valueOf(rs.getString("origem")),
        cenarioId,
        Optional.ofNullable(rs.getString("convite_resumo")),
        rs.getLong("versao"),
        retrato,
        Objects.requireNonNull(instante(rs, "aberto_em")),
        Optional.ofNullable(instante(rs, "termina_em")),
        Optional.ofNullable(instante(rs, "encerrado_em")),
        Optional.ofNullable(rs.getString("motivo")));
  }

  private Instant agoraSql() {
    return Objects.requireNonNull(
        jdbc.sql("select clock_timestamp()")
            .query((rs, linha) -> rs.getObject(1, OffsetDateTime.class).toInstant())
            .single());
  }

  private static boolean violouIndiceContaAtiva(DuplicateKeyException erro) {
    for (Throwable causa = erro; causa != null; causa = causa.getCause()) {
      if (causa instanceof PSQLException psql) {
        ServerErrorMessage mensagem = psql.getServerErrorMessage();
        if (mensagem != null && INDICE_CONTA_ATIVA.equals(mensagem.getConstraint())) {
          return true;
        }
      }
    }
    return false;
  }

  private static UUID uuid(String id) {
    return UUID.fromString(Objects.requireNonNull(id));
  }

  private static @Nullable UUID uuidOpcional(@Nullable String id) {
    if (id == null) {
      return null;
    }
    try {
      return UUID.fromString(id);
    } catch (IllegalArgumentException invalido) {
      return null;
    }
  }

  private static @Nullable OffsetDateTime utc(@Nullable Instant instante) {
    return instante == null ? null : OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }

  private static @Nullable Instant instante(ResultSet rs, String coluna) throws SQLException {
    OffsetDateTime valor = rs.getObject(coluna, OffsetDateTime.class);
    return valor == null ? null : valor.toInstant();
  }

  private static void exigirTransacao() {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalTransactionStateException("Operação de encontro exige transação");
    }
  }
}
