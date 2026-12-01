package bipotheking.net.duora.encontro.infra;

import bipotheking.net.duora.encontro.RepositorioDeSalas;
import bipotheking.net.duora.game.Assento;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** V56. Cada SELECT observa linha e projeções no mesmo snapshot MVCC. */
@Component
public final class SalasJdbc implements RepositorioDeSalas {

  private static final String COLUNAS =
      """
      select s.*, c.tipo as tipo_convite, c.convite_resumo as indice_convite,
        coalesce((select jsonb_object_agg(a.assento, a.token_resumo)
          from sala_assento a where a.sala_id = s.id), '{}'::jsonb)::text as assentos,
        coalesce((select jsonb_object_agg(a.assento, a.conta_id::text)
          from sala_conta_ativa a where a.sala_id = s.id), '{}'::jsonb)::text as contas
      from sala_compartilhada s left join sala_convite c on c.sala_id = s.id
      """;
  private static final TypeReference<Map<Assento, String>> MAPA = new TypeReference<>() {};

  private final JdbcClient jdbc;
  private final CodecDaSala codec;
  private final JsonMapper json;

  SalasJdbc(JdbcClient jdbc, CodecDaSala codec, JsonMapper json) {
    this.jdbc = jdbc;
    this.codec = codec;
    this.json = json;
  }

  @Override
  public void travarEstado() {
    exigirTransacao();
    jdbc.sql("select pg_advisory_xact_lock(hashtext('duora.salas.registry'), 0)")
        .query((rs, linha) -> Boolean.TRUE)
        .single();
  }

  @Override
  public Instant agora() {
    return jdbc.sql("select clock_timestamp()")
        .query((rs, linha) -> rs.getObject(1, OffsetDateTime.class).toInstant())
        .single();
  }

  @Override
  public List<Registro> todas() {
    return jdbc.sql(COLUNAS + " order by s.id").query(this::ler).list();
  }

  @Override
  public Optional<Registro> porId(String id) {
    return jdbc.sql(COLUNAS + " where s.id = :id").param("id", id).query(this::ler).optional();
  }

  @Override
  public Optional<Registro> porToken(String resumo) {
    return jdbc.sql(
            COLUNAS
                + " where s.id = (select sala_id from sala_assento where token_resumo = :resumo)")
        .param("resumo", resumo)
        .query(this::ler)
        .optional();
  }

  @Override
  public Optional<Registro> porConvite(String tipo, String resumo) {
    return jdbc.sql(COLUNAS + " where c.tipo = :tipo and c.convite_resumo = :resumo")
        .param("tipo", tipo)
        .param("resumo", resumo)
        .query(this::ler)
        .optional();
  }

  @Override
  public void gravar(Registro registro) {
    exigirTransacao();
    Map<Assento, UUID> contas =
        registro.conteudo() == null ? Map.of() : CodecDaSala.contas(registro.conteudo());
    codec.conferir(registro, contas);
    String snapshot = registro.conteudo() == null ? null : codec.escrever(registro.conteudo());
    jdbc.sql(
            """
            insert into sala_compartilhada (id, tipo, cenario_id, aberta_em, ultima_acao,
                ocupa_vaga_desde, resumo_convite, convite_valor, encerrada_em, motivo,
                versao_snapshot, snapshot)
            values (:id, :tipo, :cenario, :aberta, :acao, :ocupa, :resumo, :convite, :encerrada,
                :motivo, :versao, cast(:snapshot as jsonb))
            on conflict (id) do update set tipo = excluded.tipo, cenario_id = excluded.cenario_id,
                aberta_em = excluded.aberta_em, ultima_acao = excluded.ultima_acao,
                ocupa_vaga_desde = excluded.ocupa_vaga_desde, resumo_convite = excluded.resumo_convite,
                convite_valor = excluded.convite_valor, encerrada_em = excluded.encerrada_em,
                motivo = excluded.motivo, versao_snapshot = excluded.versao_snapshot,
                snapshot = excluded.snapshot
            """)
        .param("id", registro.id())
        .param("tipo", registro.tipo())
        .param("cenario", registro.cenario())
        .param("aberta", instante(registro.abertaEm()))
        .param("acao", instante(registro.ultimaAcao()))
        .param("ocupa", instante(registro.ocupaVagaDesde()))
        .param("resumo", registro.resumoConvite())
        .param("convite", registro.convite())
        .param("encerrada", instante(registro.encerradaEm()))
        .param("motivo", registro.motivo())
        .param("versao", CodecDaSala.VERSAO)
        .param("snapshot", snapshot)
        .update();
    jdbc.sql("delete from sala_assento where sala_id = :id").param("id", registro.id()).update();
    jdbc.sql("delete from sala_convite where sala_id = :id").param("id", registro.id()).update();
    jdbc.sql("delete from sala_conta_ativa where sala_id = :id")
        .param("id", registro.id())
        .update();
    registro
        .assentosEmitidos()
        .forEach((assento, resumo) ->
            jdbc.sql(
                    "insert into sala_assento (sala_id, assento, token_resumo) values (:id,"
                        + " :assento, :resumo)")
                .param("id", registro.id())
                .param("assento", assento.name())
                .param("resumo", resumo)
                .update());
    if (registro.convite() != null) {
      jdbc.sql(
              "insert into sala_convite (tipo, convite_resumo, sala_id) values (:tipo, :resumo,"
                  + " :id)")
          .param("tipo", registro.tipo())
          .param("resumo", registro.resumoConvite())
          .param("id", registro.id())
          .update();
    }
    contas.forEach((assento, conta) ->
        jdbc.sql(
                "insert into sala_conta_ativa (conta_id, sala_id, assento) values (:conta, :id,"
                    + " :assento)")
            .param("conta", conta)
            .param("id", registro.id())
            .param("assento", assento.name())
            .update());
  }

  @Override
  public void remover(String id) {
    exigirTransacao();
    jdbc.sql("delete from sala_compartilhada where id = :id").param("id", id).update();
  }

  private Registro ler(ResultSet rs, int linha) throws SQLException {
    try {
      if (rs.getInt("versao_snapshot") != CodecDaSala.VERSAO) {
        throw invalido();
      }
      Map<Assento, String> assentos = json.readValue(rs.getString("assentos"), MAPA);
      Map<Assento, UUID> contas = new EnumMap<>(Assento.class);
      json.readValue(rs.getString("contas"), MAPA)
          .forEach((assento, conta) -> contas.put(assento, UUID.fromString(conta)));
      String carga = rs.getString("snapshot");
      Registro registro =
          new Registro(
              rs.getString("id"),
              rs.getString("tipo"),
              rs.getString("cenario_id"),
              Objects.requireNonNull(instante(rs, "aberta_em")),
              Objects.requireNonNull(instante(rs, "ultima_acao")),
              instante(rs, "ocupa_vaga_desde"),
              rs.getString("resumo_convite"),
              rs.getString("convite_valor"),
              instante(rs, "encerrada_em"),
              rs.getString("motivo"),
              carga == null
                  ? null
                  : codec.ler(carga, rs.getString("cenario_id"), rs.getInt("versao_snapshot")),
              assentos);
      codec.conferir(registro, contas);
      String tipoConvite = rs.getString("tipo_convite");
      if (registro.convite() == null) {
        if (tipoConvite != null) {
          throw invalido();
        }
      } else if (!registro.tipo().equals(tipoConvite)
          || !registro.resumoConvite().equals(rs.getString("indice_convite"))
          || !registro.resumoConvite().equals(resumo(registro.convite()))) {
        throw invalido();
      }
      return registro;
    } catch (RuntimeException falha) {
      throw invalido();
    }
  }

  private static String resumo(String valor) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException impossivel) {
      throw new IllegalStateException("SHA-256 obrigatório");
    }
  }

  private static @Nullable OffsetDateTime instante(@Nullable Instant instante) {
    return instante == null ? null : OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }

  private static @Nullable Instant instante(ResultSet rs, String coluna) throws SQLException {
    OffsetDateTime valor = rs.getObject(coluna, OffsetDateTime.class);
    return valor == null ? null : valor.toInstant();
  }

  private static void exigirTransacao() {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalTransactionStateException("Operação de sala exige transação");
    }
  }

  private static IllegalStateException invalido() {
    return new IllegalStateException("Estado persistido de sala inválido");
  }
}
