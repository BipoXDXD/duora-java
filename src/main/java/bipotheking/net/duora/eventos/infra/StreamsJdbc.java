package bipotheking.net.duora.eventos.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.eventos.dominio.RepositorioDeStreams;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.web.CodigoWeb;
import java.sql.Types;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

/** Leases, geração e mailbox no PostgreSQL. O relógio é sempre o do banco. */
@Component
class StreamsJdbc implements RepositorioDeStreams {
  private static final String JOINS =
      """
      join stream_conta g on g.conta_id = s.conta_id
      join sessao se on se.id = s.sessao_id and se.conta_id = s.conta_id
      join conta c on c.id = s.conta_id
      """;
  private static final String VALIDO =
      """
      s.geracao = g.geracao and c.estado = 'ATIVA'
      and se.expira_em > clock_timestamp()
      and s.vence_em > clock_timestamp() and s.termina_em > clock_timestamp()
      """;

  private final JdbcClient jdbc;
  private final TransacoesCurtas transacoes;
  private final JsonMapper json;

  StreamsJdbc(JdbcClient jdbc, PlatformTransactionManager gerenciador, JsonMapper json) {
    this.jdbc = jdbc;
    transacoes = new TransacoesCurtas(jdbc, gerenciador);
    this.json = json;
  }

  /**
   * Existe antes da primeira geração. Cada caminho atual toma uma única conta por transação
   * (reentradas da exclusão usam a mesma conta); não há lote de chaves hash nesta guarda. Um futuro
   * fluxo com várias contas precisa ordenar/deduplicar as chaves efetivas primeiro.
   */
  private void travarConta(ContaId conta) {
    jdbc.sql(
            "select pg_advisory_xact_lock(hashtext('duora.streams.conta'), hashtext(cast(:conta as"
                + " text)))")
        .param("conta", conta.valor())
        .query((rs, linha) -> Boolean.TRUE)
        .single();
  }

  private void travarStreamsDaConta(ContaId conta) {
    jdbc.sql("select id from stream_sse where conta_id = :conta order by ordem for update")
        .param("conta", conta.valor())
        .query(UUID.class)
        .list();
  }

  private void travarStreamsDaInstancia(UUID instancia, Collection<UUID> streams, boolean excluir) {
    jdbc.sql(
            "select id from stream_sse where instancia_id = :instancia and id in (:ids) "
                + (excluir ? "order by ordem for update" : "order by ordem for no key update"))
        .param("instancia", instancia)
        .param("ids", streams)
        .query(UUID.class)
        .list();
  }

  @Override
  public Registro abrir(
      UUID id,
      UUID instancia,
      ContaId conta,
      UUID sessao,
      Optional<UUID> clienteId,
      Duration lease,
      Duration maxima) {
    return transacoes.executar(() -> {
      travarConta(conta);
      boolean valida =
          jdbc.sql(
                  """
                  select exists(select 1 from sessao se join conta c on c.id = se.conta_id
                  where se.id = :sessao and c.id = :conta and c.estado = 'ATIVA'
                    and se.expira_em > clock_timestamp())
                  """)
              .param("sessao", sessao)
              .param("conta", conta.valor())
              .query(Boolean.class)
              .single();
      if (!valida) {
        throw new ErroDeNegocio(CodigoWeb.NAO_AUTENTICADO, "Entre para continuar.");
      }
      // A recusa não deixa geração, nem se o chamador capturar o erro numa transação externa.
      jdbc.sql("insert into stream_conta (conta_id) values (:conta) on conflict do nothing")
          .param("conta", conta.valor())
          .update();
      long geracao =
          jdbc.sql("select geracao from stream_conta where conta_id = :conta for update")
              .param("conta", conta.valor())
              .query(Long.class)
              .single();
      travarStreamsDaConta(conta);
      jdbc.sql(
              """
              insert into stream_sse
                (id, instancia_id, conta_id, sessao_id, cliente_id, geracao, aberto_em, vence_em, termina_em)
              select :id, :instancia, :conta, :sessao, :cliente, :geracao, agora,
                agora + (:lease * interval '1 millisecond'), agora + (:maxima * interval '1 millisecond')
              from (select clock_timestamp() as agora) tempo
              """)
          .param("id", id)
          .param("instancia", instancia)
          .param("conta", conta.valor())
          .param("sessao", sessao)
          .param("cliente", clienteId.orElse(null), Types.OTHER)
          .param("geracao", geracao)
          .param("lease", Math.min(lease.toMillis(), maxima.toMillis()))
          .param("maxima", maxima.toMillis())
          .update();
      jdbc.sql(
              "update stream_sse set substituido = true where id in ("
                  + "select s.id from stream_sse s "
                  + JOINS
                  + "where s.conta_id = :conta and not s.substituido and "
                  + VALIDO
                  + " order by s.ordem desc offset 3)")
          .param("conta", conta.valor())
          .update();
      return new Registro(id, instancia, conta, sessao, geracao, clienteId);
    });
  }

  @Override
  public Situacao situacao(Registro registro) {
    return transacoes.executar(() ->
        jdbc.sql(
                "select case when s.substituido then 'SUBSTITUIDO' else 'ATIVO' end from stream_sse"
                    + " s "
                    + JOINS
                    + "where s.id = :id and s.instancia_id = :instancia and s.conta_id = :conta and"
                    + " s.sessao_id = :sessao and s.geracao = :geracao and "
                    + VALIDO)
            .param("id", registro.id())
            .param("instancia", registro.instancia())
            .param("conta", registro.conta().valor())
            .param("sessao", registro.sessao())
            .param("geracao", registro.geracao())
            .query(String.class)
            .optional()
            .map(Situacao::valueOf)
            .orElse(Situacao.INVALIDO));
  }

  @Override
  public Map<UUID, Situacao> renovar(UUID instancia, Collection<UUID> streams, Duration lease) {
    if (streams.isEmpty()) {
      return Map.of();
    }
    return transacoes.executar(() -> {
      // O WHERE temporal de um UPDATE não garante requalificação após uma espera lock-only.
      // Primeiro todos os row locks; só o comando seguinte consulta clock_timestamp().
      travarStreamsDaInstancia(instancia, streams, false);
      Map<UUID, Situacao> resultado = new HashMap<>();
      streams.forEach(id -> resultado.put(id, Situacao.INVALIDO));
      jdbc.sql(
              """
              with renovados as (
                update stream_sse s set vence_em = least(s.termina_em,
                  clock_timestamp() + (:lease * interval '1 millisecond'))
                from stream_conta g, sessao se, conta c
                where s.id in (:ids) and s.instancia_id = :instancia and not s.substituido
                  and g.conta_id = s.conta_id and se.id = s.sessao_id and se.conta_id = s.conta_id
                  and c.id = s.conta_id and
              """
                  + VALIDO
                  + " returning s.id) "
                  + "select s.id, case when r.id is not null then 'ATIVO' "
                  + "when s.substituido then 'SUBSTITUIDO' else 'INVALIDO' end as situacao "
                  + "from stream_sse s "
                  + JOINS
                  + " left join renovados r on r.id = s.id "
                  + "where s.id in (:ids) and s.instancia_id = :instancia and "
                  + VALIDO)
          .param("ids", streams)
          .param("instancia", instancia)
          .param("lease", lease.toMillis())
          .query((rs, linha) ->
              Map.entry(rs.getObject("id", UUID.class), Situacao.valueOf(rs.getString("situacao"))))
          .list()
          .forEach(item -> resultado.put(item.getKey(), item.getValue()));
      return Map.copyOf(resultado);
    });
  }

  @Override
  public Set<ContaId> conectadas(Collection<ContaId> contas) {
    if (contas.isEmpty()) {
      return Set.of();
    }
    return transacoes.executar(() ->
        Set.copyOf(
            jdbc.sql(
                    "select distinct s.conta_id from stream_sse s "
                        + JOINS
                        + "where s.conta_id in (:contas) and not s.substituido and "
                        + VALIDO)
                .param("contas", contas.stream().map(ContaId::valor).toList())
                .query((rs, linha) -> new ContaId(rs.getObject("conta_id", UUID.class)))
                .list()));
  }

  @Override
  public void encerrar(ContaId conta) {
    transacoes.executar(() -> {
      travarConta(conta);
      jdbc.sql("update stream_conta set geracao = geracao + 1 where conta_id = :conta")
          .param("conta", conta.valor())
          .update();
    });
  }

  @Override
  public void excluir(ContaId conta) {
    transacoes.executar(() -> {
      travarConta(conta);
      jdbc.sql("select geracao from stream_conta where conta_id = :conta for update")
          .param("conta", conta.valor())
          .query(Long.class)
          .optional();
      travarStreamsDaConta(conta);
      jdbc.sql("delete from stream_sse where conta_id = :conta")
          .param("conta", conta.valor())
          .update();
      jdbc.sql("delete from stream_conta where conta_id = :conta")
          .param("conta", conta.valor())
          .update();
    });
  }

  @Override
  public void fechar(UUID instancia, Collection<UUID> streams) {
    if (streams.isEmpty()) {
      return;
    }
    transacoes.executar(() -> {
      // DELETE já obtém todos os locks exclusivos na ordem; não faz upgrades fora de ordem.
      travarStreamsDaInstancia(instancia, streams, true);
      jdbc.sql("delete from stream_sse where instancia_id = :instancia and id in (:ids)")
          .param("instancia", instancia)
          .param("ids", streams)
          .update();
    });
  }

  @Override
  public void fecharInstancia(UUID instancia) {
    transacoes.executar(() -> {
      jdbc.sql(
              "select id from stream_sse where instancia_id = :instancia order by ordem for update")
          .param("instancia", instancia)
          .query(UUID.class)
          .list();
      jdbc.sql("delete from stream_sse where instancia_id = :instancia")
          .param("instancia", instancia)
          .update();
    });
  }

  @Override
  public void publicarEfemeroParaCliente(
      ContaId conta, UUID sessaoId, UUID clienteId, Evento evento, Duration validade) {
    String dados = json.writeValueAsString(evento.dados());
    transacoes.executar(() -> {
      travarConta(conta);
      if (jdbc.sql("select geracao from stream_conta where conta_id = :conta for update")
          .param("conta", conta.valor())
          .query(Long.class)
          .optional()
          .isEmpty()) {
        return;
      }
      jdbc.sql(
              "insert into stream_efemero (stream_id, nome, dados, vence_em) select s.id, :nome,"
                  + " cast(:dados as jsonb), clock_timestamp() + (:ttl * interval '1 millisecond')"
                  + " from stream_sse s "
                  + JOINS
                  + "where s.conta_id = :conta and s.sessao_id = :sessao and s.cliente_id = :cliente"
                  + " and not s.substituido and "
                  + VALIDO
                  + " order by s.ordem")
          .param("nome", evento.nome())
          .param("dados", dados)
          .param("ttl", validade.toMillis())
          .param("conta", conta.valor())
          .param("sessao", sessaoId)
          .param("cliente", clienteId)
          .update();
    });
  }

  @Override
  public void publicarEfemero(ContaId conta, Evento evento, Duration validade) {
    String dados = json.writeValueAsString(evento.dados());
    transacoes.executar(() -> {
      travarConta(conta);
      if (jdbc.sql("select geracao from stream_conta where conta_id = :conta for update")
          .param("conta", conta.valor())
          .query(Long.class)
          .optional()
          .isEmpty()) {
        return;
      }
      jdbc.sql(
              "insert into stream_efemero (stream_id, nome, dados, vence_em) select s.id, :nome,"
                  + " cast(:dados as jsonb), clock_timestamp() + (:ttl * interval '1 millisecond')"
                  + " from stream_sse s "
                  + JOINS
                  + "where s.conta_id = :conta and not s.substituido and "
                  + VALIDO
                  + " order by s.ordem")
          .param("nome", evento.nome())
          .param("dados", dados)
          .param("ttl", validade.toMillis())
          .param("conta", conta.valor())
          .update();
    });
  }

  @Override
  public List<Efemero> retirarEfemeros(UUID instancia, int limite) {
    return transacoes.executar(() ->
        jdbc.sql(
                """
                with retirados as (
                  delete from stream_efemero where id in (
                    select e.id from stream_efemero e join stream_sse s on s.id = e.stream_id
                    where s.instancia_id = :instancia order by e.id limit :limite
                    for update of e skip locked)
                  returning id, stream_id, nome, dados, vence_em)
                select stream_id, nome, dados::text as dados from retirados
                where vence_em > clock_timestamp() order by id
                """)
            .param("instancia", instancia)
            .param("limite", limite)
            .query((rs, linha) ->
                new Efemero(
                    rs.getObject("stream_id", UUID.class),
                    rs.getString("nome"),
                    rs.getString("dados")))
            .list());
  }

  @Override
  public int expirar(int limite) {
    int leasesEGeracoes = transacoes.executar(() -> expirarLeasesEGeracoes(limite));
    // Esta transação só toma locks de mailbox e termina aqui: nunca sobe depois a geração/lease.
    // Na manutenção própria, a fase anterior já commitou. Se houver transação externa, a
    // ordem continua geração -> lease -> mailbox; esta fase nunca adquire outro ancestral.
    return leasesEGeracoes
        + transacoes.executar(() ->
            jdbc.sql(
                    """
                    delete from stream_efemero where id in (
                      select id from stream_efemero where vence_em <= clock_timestamp()
                      order by id limit :limite for update skip locked)
                    """)
                .param("limite", limite)
                .update());
  }

  private int expirarLeasesEGeracoes(int limite) {
    String valido =
        "exists (select 1 from stream_conta g, sessao se, conta c "
            + "where g.conta_id = s.conta_id and se.id = s.sessao_id and se.conta_id = s.conta_id "
            + "and c.id = s.conta_id and "
            + VALIDO
            + ")";
    List<UUID> contas =
        jdbc.sql(
                "select g.conta_id from stream_conta g join conta c on c.id = g.conta_id "
                    + "where c.estado = 'EXCLUIDA' or exists (select 1 from stream_sse s "
                    + "where s.conta_id = g.conta_id and not "
                    + valido
                    + ") "
                    + "order by g.conta_id limit :limite for update of g skip locked")
            .param("limite", limite)
            .query(UUID.class)
            .list();
    String semGeracao =
        "not exists (select 1 from stream_conta ausente where ausente.conta_id = s.conta_id)";
    var selecionar =
        jdbc.sql(
                "select s.id from stream_sse s where ("
                    + (contas.isEmpty() ? semGeracao : "s.conta_id in (:contas) or " + semGeracao)
                    + ") and not "
                    + valido
                    + " order by s.ordem limit :limite for update of s skip locked")
            .param("limite", limite);
    if (!contas.isEmpty()) {
      selecionar.param("contas", contas);
    }
    List<UUID> streams = selecionar.query(UUID.class).list();
    int apagados =
        streams.isEmpty()
            ? 0
            : jdbc.sql("delete from stream_sse s where s.id in (:ids) and not " + valido)
                .param("ids", streams)
                .update();
    if (!contas.isEmpty()) {
      // Defesa para resíduos antigos; a exclusão normal já remove estas linhas na própria tx.
      apagados +=
          jdbc.sql(
                  "delete from stream_conta g where g.conta_id in (:contas) and exists (select 1"
                      + " from conta c where c.id = g.conta_id and c.estado = 'EXCLUIDA') and not"
                      + " exists (select 1 from stream_sse s where s.conta_id = g.conta_id)")
              .param("contas", contas)
              .update();
    }
    return apagados;
  }
}
