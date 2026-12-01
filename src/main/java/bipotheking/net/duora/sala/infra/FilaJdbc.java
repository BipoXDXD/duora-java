package bipotheking.net.duora.sala.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.sala.EstadoNaFila;
import bipotheking.net.duora.sala.dominio.EntradaNaFila;
import bipotheking.net.duora.sala.dominio.RepositorioDaFila;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** {@link RepositorioDaFila} sobre a tabela {@code fila_espera} (V53). */
@Component
class FilaJdbc implements RepositorioDaFila {

  private static final String COLUNAS =
      "conta_id, entrou_em, de_teste, ausente_desde, encontro_id, cenario_id, pareado_em";

  /** Chave da trava do ciclo ({@code pg_try_advisory_xact_lock}). */
  private static final String CHAVE_DO_CICLO = "duora.ciclo-de-pareamento";

  /** Duas chaves inteiras: espaço distinto das travas de um inteiro de eventos e fotos. */
  private static final String NAMESPACE_DOS_ENCONTROS = "duora.encontros.conta:";

  private final JdbcClient jdbc;
  private final JsonMapper json;

  FilaJdbc(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void travarContasParaEncontro(Collection<ContaId> contas) {
    // Ordena a chave efetiva: até uma colisão entre UUIDs mantém a mesma ordem de aquisição.
    contas.stream()
        .map(ContaId::valor)
        .map(UUID::hashCode)
        .distinct()
        .sorted()
        .forEach(chave ->
            jdbc.sql("select pg_advisory_xact_lock(hashtext(:namespace), :conta)")
                .param("namespace", NAMESPACE_DOS_ENCONTROS)
                .param("conta", chave)
                .query((rs, linha) -> Boolean.TRUE)
                .single());
  }

  @Override
  public boolean inserir(ContaId conta, Instant entrouEm, boolean deTeste) {
    return jdbc.sql(
                """
                insert into fila_espera (conta_id, entrou_em, de_teste)
                values (:conta, :entrouEm, :deTeste)
                on conflict (conta_id) do nothing
                """)
            .param("conta", conta.valor())
            .param("entrouEm", OffsetDateTime.ofInstant(entrouEm, ZoneOffset.UTC))
            .param("deTeste", deTeste)
            .update()
        == 1;
  }

  @Override
  public Optional<EntradaNaFila> daConta(ContaId conta) {
    return jdbc.sql("select " + COLUNAS + " from fila_espera where conta_id = :conta")
        .param("conta", conta.valor())
        .query(FilaJdbc::entrada)
        .optional();
  }

  @Override
  public Optional<EntradaNaFila> remover(ContaId conta) {
    return jdbc.sql("delete from fila_espera where conta_id = :conta returning " + COLUNAS)
        .param("conta", conta.valor())
        .query(FilaJdbc::entrada)
        .optional();
  }

  @Override
  public int posicaoDe(ContaId conta) {
    return jdbc.sql(
            """
            select count(*) from fila_espera f, fila_espera eu
            where eu.conta_id = :conta and eu.encontro_id is null and f.encontro_id is null
              and (f.entrou_em, f.conta_id) <= (eu.entrou_em, eu.conta_id)
            """)
        .param("conta", conta.valor())
        .query(Integer.class)
        .single();
  }

  @Override
  public List<EntradaNaFila> esperandoDesde(Instant limite) {
    return jdbc.sql(
            "select "
                + COLUNAS
                + """
                 from fila_espera
                where encontro_id is null and entrou_em <= :limite
                order by entrou_em, conta_id
                """)
        .param("limite", OffsetDateTime.ofInstant(limite, ZoneOffset.UTC))
        .query(FilaJdbc::entrada)
        .list();
  }

  @Override
  public long tamanho() {
    return jdbc.sql("select count(*) from fila_espera").query(Long.class).single();
  }

  @Override
  public boolean travarCiclo() {
    return jdbc.sql("select pg_try_advisory_xact_lock(hashtext(:chave))")
        .param("chave", CHAVE_DO_CICLO)
        .query(Boolean.class)
        .single();
  }

  @Override
  public List<EntradaNaFila> travarLote(int limite) {
    return jdbc.sql(
            "select "
                + COLUNAS
                + """
                 from fila_espera
                order by entrou_em, conta_id
                for update skip locked
                limit :limite
                """)
        .param("limite", limite)
        .query(FilaJdbc::entrada)
        .list();
  }

  @Override
  public Optional<List<EntradaNaFila>> travarEncontro(String encontroId) {
    List<EntradaNaFila> linhas =
        jdbc.sql(
                "select "
                    + COLUNAS
                    + """
                     from fila_espera where encontro_id = :encontro
                    order by entrou_em, conta_id for update skip locked
                    """)
            .param("encontro", encontroId)
            .query(FilaJdbc::entrada)
            .list();
    if (linhas.size() < 2) {
      int existentes =
          jdbc.sql("select count(*) from fila_espera where encontro_id = :encontro")
              .param("encontro", encontroId)
              .query(Integer.class)
              .single();
      if (existentes > linhas.size()) {
        return Optional.empty();
      }
    }
    return Optional.of(linhas);
  }

  @Override
  public void marcarAusencia(ContaId conta, @Nullable Instant desde) {
    jdbc.sql("update fila_espera set ausente_desde = :desde where conta_id = :conta")
        .param("desde", desde == null ? null : OffsetDateTime.ofInstant(desde, ZoneOffset.UTC))
        .param("conta", conta.valor())
        .update();
  }

  @Override
  public void parear(ContaId conta, String encontroId, String cenarioId, Instant pareadoEm) {
    jdbc.sql(
            """
            update fila_espera
            set encontro_id = :encontro, cenario_id = :cenario, pareado_em = :pareadoEm,
                ausente_desde = null
            where conta_id = :conta
            """)
        .param("encontro", encontroId)
        .param("cenario", cenarioId)
        .param("pareadoEm", OffsetDateTime.ofInstant(pareadoEm, ZoneOffset.UTC))
        .param("conta", conta.valor())
        .update();
  }

  @Override
  public void devolver(ContaId conta) {
    jdbc.sql(
            """
            update fila_espera
            set encontro_id = null, cenario_id = null, pareado_em = null, ausente_desde = null
            where conta_id = :conta
            """)
        .param("conta", conta.valor())
        .update();
  }

  @Override
  public Map<ContaId, EstadoNaFila> ultimosEstadosPublicados(Collection<ContaId> contas) {
    if (contas.isEmpty()) {
      return Map.of();
    }
    Map<ContaId, EstadoNaFila> estados = new HashMap<>();
    jdbc.sql(
            """
            select distinct on (conta_id) conta_id, nome, dados::text as dados
            from evento_conta
            where conta_id in (:contas) and nome in ('fila.estado', 'fila.pareado')
            order by conta_id, seq desc
            """)
        .param("contas", contas.stream().map(ContaId::valor).toList())
        .query(rs -> {
          if ("fila.estado".equals(rs.getString("nome"))) {
            ContaId conta = new ContaId(rs.getObject("conta_id", UUID.class));
            lerEstado(rs.getString("dados")).ifPresent(estado -> estados.put(conta, estado));
          }
        });
    return Map.copyOf(estados);
  }

  /** Um estado gravado que não se lê mais (formato antigo) conta como ausente. */
  private Optional<EstadoNaFila> lerEstado(String dados) {
    try {
      return Optional.of(json.readValue(dados, EstadoNaFila.class));
    } catch (JacksonException ilegivel) {
      return Optional.empty();
    }
  }

  private static EntradaNaFila entrada(ResultSet rs, int linha) throws SQLException {
    return new EntradaNaFila(
        new ContaId(rs.getObject("conta_id", UUID.class)),
        rs.getObject("entrou_em", OffsetDateTime.class).toInstant(),
        rs.getBoolean("de_teste"),
        instante(rs, "ausente_desde"),
        rs.getString("encontro_id"),
        rs.getString("cenario_id"),
        instante(rs, "pareado_em"));
  }

  private static @Nullable Instant instante(ResultSet rs, String coluna) throws SQLException {
    OffsetDateTime valor = rs.getObject(coluna, OffsetDateTime.class);
    return valor == null ? null : valor.toInstant();
  }
}
