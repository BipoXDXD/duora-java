package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.PresencaDeEventos;
import bipotheking.net.duora.notificacao.AutorizacaoDeAvisoDeChamada;
import bipotheking.net.duora.notificacao.AvisoDeConversa;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.notificacao.Outbox;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.sala.GuardasDeContas;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.query.NativeQuery;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** DML e projeções pelo único dono das tabelas; nenhuma transação desta classe chama a rede. */
@Repository
@Transactional
class CoordenacaoDeAvisosJpa implements CoordenacaoDeAvisos {
  static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
  private static final String COLUNAS =
      """
      id,destino,conexao_id,mensagem_id,chamada_id,tipo,estado,claim_token,claim_ate,limite_em,
      tentativa_id,tentativa_valida_ate,criada_em
      """;
  private static final String CONTEXTO_ELEGIVEL =
      """
      from conexao c
      join conta a on a.id = c.conta_menor and a.estado = 'ATIVA'
      join conta b on b.id = c.conta_maior and b.estado = 'ATIVA'
      left join perfil pa on pa.conta_id = a.id
      left join perfil pb on pb.conta_id = b.id
      left join preferencia_conversa p on p.conexao_id = c.id and p.conta_id = :destino
      where c.id = :conexao and :destino in (c.conta_menor,c.conta_maior)
        and c.desfeita_em is null and pa.pausada_em is null and pb.pausada_em is null
        and coalesce(p.avisos,true)
        and not exists(select 1 from bloqueio bq
          where (bq.quem = c.conta_menor and bq.alvo = c.conta_maior)
             or (bq.quem = c.conta_maior and bq.alvo = c.conta_menor))
      """;
  private static final String PENDENCIA =
      """
      select case when ultima.id is null then 'P:' || c.id::text
        else 'R:' || c.id::text || ':' || primeira.id::text end
      from conexao c
      join conta a on a.id = c.conta_menor and a.estado = 'ATIVA'
      join conta b on b.id = c.conta_maior and b.estado = 'ATIVA'
      left join perfil pa on pa.conta_id = a.id
      left join perfil pb on pb.conta_id = b.id
      left join preferencia_conversa p on p.conexao_id = c.id and p.conta_id = :destino
      left join lateral (select m.id,m.autor,m.criada_em from mensagem_conexao m
        where m.conexao_id = c.id order by m.seq desc limit 1) ultima on true
      left join lateral (select m.id from mensagem_conexao m
        where m.conexao_id = c.id and m.autor <> :destino
          and m.seq > coalesce((select max(minha.seq) from mensagem_conexao minha
            where minha.conexao_id = c.id and minha.autor = :destino),0)
        order by m.seq limit 1) primeira on true
      where c.id = :conexao and :destino in (c.conta_menor,c.conta_maior)
        and c.desfeita_em is null and pa.pausada_em is null and pb.pausada_em is null
        and coalesce(p.avisos,true) and p.oculta_em is null
        and not exists(select 1 from bloqueio bq
          where (bq.quem = c.conta_menor and bq.alvo = c.conta_maior)
             or (bq.quem = c.conta_maior and bq.alvo = c.conta_menor))
        and ((ultima.id is null and c.criada_em <= cast(:agora as timestamptz) - interval '24 hours')
          or (ultima.autor <> :destino and ultima.criada_em <= cast(:agora as timestamptz) - interval '48 hours'))
      """;
  private final EntityManager entidades;
  private final Outbox outbox;
  private final GuardasDeContas guardas;
  private final PresencaDeEventos presenca;
  private final GeradorDeIds ids;
  private final @Nullable AutorizacaoDeAvisoDeChamada autorizacaoChamada;

  CoordenacaoDeAvisosJpa(
      EntityManager entidades,
      Outbox outbox,
      GuardasDeContas guardas,
      PresencaDeEventos presenca,
      GeradorDeIds ids) {
    this(entidades, outbox, guardas, presenca, ids, List.of());
  }

  @Autowired
  CoordenacaoDeAvisosJpa(
      EntityManager entidades,
      Outbox outbox,
      GuardasDeContas guardas,
      PresencaDeEventos presenca,
      GeradorDeIds ids,
      List<AutorizacaoDeAvisoDeChamada> autorizacoesChamada) {
    this.entidades = entidades;
    this.outbox = outbox;
    this.guardas = guardas;
    this.presenca = presenca;
    this.ids = ids;
    if (autorizacoesChamada.size() > 1) {
      throw new IllegalStateException(
          "Mais de um AutorizacaoDeAvisoDeChamada registrado: " + autorizacoesChamada.size());
    }
    this.autorizacaoChamada = autorizacoesChamada.isEmpty() ? null : autorizacoesChamada.getFirst();
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public UUID registrarIntencaoDeMensagem(
      UUID destinoId, UUID conexao, UUID mensagem, Instant criada) {
    ContaId destino = new ContaId(destinoId);
    UUID id = ids.novo();
    int criadas =
        dml(
            """
            insert into aviso_conversa_intencao(id,destino,conexao_id,mensagem_id,tipo,criada_em,limite_em)
            values(:id,:destino,:conexao,:mensagem,'MENSAGEM',:criada,:limite)
            on conflict (destino,conexao_id,mensagem_id) where tipo = 'MENSAGEM' do nothing
            """,
            Map.of(
                "id",
                id,
                "destino",
                destino.valor(),
                "conexao",
                conexao,
                "mensagem",
                mensagem,
                "criada",
                criada,
                "limite",
                criada.plusSeconds(3600)));
    if (criadas == 1) {
      outbox.registrar(
          AvisoDeConversa.TIPO, "push:" + destino.valor(), new AvisoDeConversa.Carga(id));
      return id;
    }
    exigirAteUma(criadas);
    return consulta(
            """
            select id from aviso_conversa_intencao where destino = :destino
              and conexao_id = :conexao and mensagem_id = :mensagem and tipo = 'MENSAGEM'
            """,
            UUID.class,
            Map.of("destino", destino.valor(), "conexao", conexao, "mensagem", mensagem))
        .getSingleResult();
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public UUID registrarIntencaoDeChamada(
      UUID destinoId, UUID conexao, UUID chamada, Instant expiraEm) {
    ContaId destino = new ContaId(destinoId);
    UUID id = ids.novo();
    Instant criada = agoraDoBanco();
    int criadas =
        dml(
            """
            insert into aviso_conversa_intencao
              (id,destino,conexao_id,chamada_id,tipo,criada_em,limite_em)
            values(:id,:destino,:conexao,:chamada,'CHAMADA',:criada,:limite)
            on conflict (destino,chamada_id) where tipo = 'CHAMADA' do nothing
            """,
            Map.of(
                "id",
                id,
                "destino",
                destino.valor(),
                "conexao",
                conexao,
                "chamada",
                chamada,
                "criada",
                criada,
                "limite",
                expiraEm));
    if (criadas == 1) {
      outbox.registrar(
          AvisoDeConversa.TIPO, "push:" + destino.valor(), new AvisoDeConversa.Carga(id));
      return id;
    }
    exigirAteUma(criadas);
    Object[] existente =
        consulta(
                """
                select id, conexao_id from aviso_conversa_intencao
                where destino = :destino and chamada_id = :chamada and tipo = 'CHAMADA'
                """,
                Object[].class,
                Map.of("destino", destino.valor(), "chamada", chamada))
            .addScalar("id", UUID.class)
            .addScalar("conexao_id", UUID.class)
            .getSingleResult();
    UUID conexaoGravada = (UUID) existente[1];
    if (!conexao.equals(conexaoGravada)) {
      throw new IllegalStateException("Intenção de chamada divergente para outra conexão");
    }
    return (UUID) existente[0];
  }

  @Override
  public ClaimDeAviso reivindicar(UUID id) {
    Optional<Intencao> atual = intencao(id, true);
    Instant agora = agoraDoBanco();
    if (atual.isEmpty() || atual.get().terminal()) return claim(SituacaoDoClaim.TERMINAL);
    Intencao i = atual.get();
    if (!agora.isBefore(i.limite())) {
      descartar(i.id(), agora);
      return claim(SituacaoDoClaim.TERMINAL);
    }
    if (i.claimAte() != null && agora.isBefore(i.claimAte())) return claim(SituacaoDoClaim.OCUPADO);
    UUID token = ids.novo();
    Instant ate = agora.plusSeconds(30);
    int alteradas =
        dml(
            """
            update aviso_conversa_intencao set estado = 'RESERVADO',claim_token = :token,
              claim_ate = :ate,versao = versao + 1
            where id = :id and estado in ('PENDENTE','RESERVADO')
              and (claim_ate is null or claim_ate <= :agora) and limite_em > :agora
            """,
            Map.of("id", id, "token", token, "ate", ate, "agora", agora));
    exigirAteUma(alteradas);
    if (alteradas == 0) return claim(SituacaoDoClaim.TERMINAL);
    return new ClaimDeAviso(
        SituacaoDoClaim.RESERVADO, Optional.of(new ReservaDeAviso(id, token, ate, i.limite())));
  }

  @Override
  public DespachoDeAviso autorizarDespacho(UUID id, UUID token) {
    Optional<Intencao> atual = travarContexto(id);
    Instant agora = agoraDoBanco();
    if (atual.isEmpty()) return terminal();
    Intencao i = atual.get();
    if (!i.claimVigente(token, agora)) return terminal();
    if (!elegivel(i, agora)) {
      descartar(id, agora);
      return terminal();
    }
    if (i.tipo() == TipoDeAviso.MENSAGEM) {
      int reservadas =
          dml(
              """
              insert into aviso_conversa_cadencia as cadencia
                (destino,conexao_id,ultima_autorizacao_em,proxima_permitida_em)
              values(:destino,:conexao,:agora,:proxima)
              on conflict(destino,conexao_id) do update
                set ultima_autorizacao_em = excluded.ultima_autorizacao_em,
                  proxima_permitida_em = excluded.proxima_permitida_em,versao = cadencia.versao + 1
                where cadencia.proxima_permitida_em <= :agora
              """,
              Map.of(
                  "destino",
                  i.destino().valor(),
                  "conexao",
                  i.conexao(),
                  "agora",
                  agora,
                  "proxima",
                  agora.plusSeconds(600)));
      exigirAteUma(reservadas);
      if (reservadas == 0) {
        Instant proxima =
            consulta(
                    """
                    select proxima_permitida_em from aviso_conversa_cadencia
                    where destino = :destino and conexao_id = :conexao
                    """,
                    Instant.class,
                    Map.of("destino", i.destino().valor(), "conexao", i.conexao()))
                .getSingleResult();
        if (!proxima.isBefore(i.limite())) {
          descartar(id, agora);
          return terminal();
        }
        liberarClaim(id, token);
        return new DespachoDeAviso(
            SituacaoDoDespacho.AGUARDAR, Optional.empty(), Optional.of(proxima), Optional.empty());
      }
    }
    // A, C e D já foram adquiridas. A cadência é protegida pelas mesmas A/C; nova leitura PG.
    agora = agoraDoBanco();
    if (!i.claimVigente(token, agora) || !elegivel(i, agora)) {
      descartar(id, agora);
      return terminal();
    }
    if (i.tipo() == TipoDeAviso.MENSAGEM) {
      exigirUma(
          dml(
              """
              update aviso_conversa_cadencia set ultima_autorizacao_em = :agora,
                proxima_permitida_em = :proxima,versao = versao + 1
              where destino = :destino and conexao_id = :conexao
              """,
              Map.of(
                  "agora",
                  agora,
                  "proxima",
                  agora.plusSeconds(600),
                  "destino",
                  i.destino().valor(),
                  "conexao",
                  i.conexao())));
    }
    if (i.tipo() == TipoDeAviso.LEMBRETE) {
      dml(
          """
          update lembrete_conversa_cobertura set autorizada_em = :agora,versao = versao + 1
          where intencao_id = :id and autorizada_em is null
          """,
          Map.of("id", id, "agora", agora));
    }
    UUID tentativa = ids.novo();
    Instant valida = minimo(agora.plusSeconds(5), i.claimAte(), i.limite());
    int alteradas =
        dml(
            """
            update aviso_conversa_intencao set tentativa_id = :tentativa,tentativa_resultado = 'INCERTO',
              tentativa_autorizada_em = :agora,tentativa_valida_ate = :valida,versao = versao + 1
            where id = :id and estado = 'RESERVADO' and claim_token = :token and claim_ate > :agora
              and limite_em > :agora
            """,
            Map.of(
                "tentativa",
                tentativa,
                "agora",
                agora,
                "valida",
                valida,
                "id",
                id,
                "token",
                token));
    exigirAteUma(alteradas);
    return alteradas == 1
        ? new DespachoDeAviso(
            SituacaoDoDespacho.LIBERADO,
            Optional.of(tentativa),
            Optional.empty(),
            Optional.of(valida))
        : terminal();
  }

  @Override
  public boolean permissaoVigente(UUID id, UUID token, UUID tentativa) {
    Optional<Intencao> atual = travarContexto(id);
    Instant agora = agoraDoBanco();
    if (atual.isEmpty()) return false;
    Intencao i = atual.get();
    if (!i.claimVigente(token, agora)
        || !tentativa.equals(i.tentativa())
        || i.validaAte() == null
        || !agora.isBefore(i.validaAte())) return false;
    if (!elegivel(i, agora)) {
      descartar(id, agora);
      return false;
    }
    // A última consulta de elegibilidade também pode esperar por I/O/pool. Este check não
    // renova a autorização persistida nem altera a cadência: apenas mede o prazo que restou.
    Instant depoisDaRevalidacao = agoraDoBanco();
    return i.claimVigente(token, depoisDaRevalidacao)
        && depoisDaRevalidacao.isBefore(i.validaAte());
  }

  @Override
  public boolean concluirTentativa(
      UUID id, UUID token, UUID tentativa, ResultadoDaTentativa resultado) {
    Instant agora = agoraDoBanco();
    int alteradas =
        dml(
            """
            update aviso_conversa_intencao set tentativa_resultado = :resultado,
              estado = case when :resultado = 'ENTREGUE' then 'ENVIADO' else 'PENDENTE' end,
              terminal_em = case when :resultado = 'ENTREGUE' then cast(:agora as timestamptz) else null end,
              claim_token = null,claim_ate = null,versao = versao + 1
            where id = :id and estado = 'RESERVADO' and claim_token = :token
              and tentativa_id = :tentativa and claim_ate > :agora
            """,
            Map.of(
                "resultado",
                resultado.name(),
                "agora",
                agora,
                "id",
                id,
                "token",
                token,
                "tentativa",
                tentativa));
    exigirAteUma(alteradas);
    return alteradas == 1;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<ContextoDoAviso> contexto(UUID id) {
    return intencao(id, false)
        .filter(i -> !i.terminal())
        .map(i ->
            new ContextoDoAviso(i.destino().valor(), i.tipo(), Optional.ofNullable(i.conexao())));
  }

  @Override
  @Transactional(readOnly = true)
  public Instant agora() {
    return agoraDoBanco();
  }

  /** Sempre consulta PostgreSQL na produção; chamado depois de cada espera por guardas/linhas. */
  Instant agoraDoBanco() {
    return consulta("select clock_timestamp()", Instant.class, Map.of()).getSingleResult();
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void descartarChamadas(UUID chamadaId) {
    java.util.Objects.requireNonNull(chamadaId, "chamadaId");
    List<UUID> pendentes =
        consulta(
                """
                select id from aviso_conversa_intencao
                where chamada_id = :chamada and tipo = 'CHAMADA'
                  and estado in ('PENDENTE', 'RESERVADO')
                order by id for update
                """,
                UUID.class,
                Map.of("chamada", chamadaId))
            .getResultList();
    if (pendentes.isEmpty()) {
      return;
    }
    Instant agora = agoraDoBanco();
    for (UUID id : pendentes) {
      descartar(id, agora);
    }
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void excluirDaConta(UUID contaId) {
    ContaId conta = new ContaId(contaId);
    // A própria e C foram herdadas do gancho -700; nunca buscar A do parceiro depois do registry.
    List<UUID> afetadas =
        consulta(
                """
                select id from conexao where :conta in (conta_menor,conta_maior) order by id
                """,
                UUID.class,
                Map.of("conta", conta.valor()))
            .getResultList();
    List<UUID> lembretesAfetados =
        afetadas.isEmpty()
            ? List.of()
            : consulta(
                    """
                    select distinct intencao_id from lembrete_conversa_cobertura
                    where conexao_id in (:conexoes) and intencao_id is not null
                    """,
                    UUID.class,
                    Map.of("conexoes", afetadas))
                .getResultList();
    if (!afetadas.isEmpty()) {
      dml(
          "delete from lembrete_conversa_cobertura where conexao_id in (:conexoes)",
          Map.of("conexoes", afetadas));
      dml(
          "delete from aviso_conversa_cadencia where conexao_id in (:conexoes)",
          Map.of("conexoes", afetadas));
    }
    List<UUID> cancelar =
        consulta(
                """
                select i.id from aviso_conversa_intencao i where i.destino = :conta
                  or i.conexao_id in (select c.id from conexao c
                    where :conta in (c.conta_menor,c.conta_maior))
                """
                    + (lembretesAfetados.isEmpty()
                        ? ""
                        : """
                          or (i.id in (:lembretes) and i.tipo = 'LEMBRETE' and i.estado in ('PENDENTE','RESERVADO')
                            and not exists(select 1 from lembrete_conversa_cobertura co where co.intencao_id = i.id))
                        """)
                    + " order by i.id for update",
                UUID.class,
                lembretesAfetados.isEmpty()
                    ? Map.of("conta", conta.valor())
                    : Map.of("conta", conta.valor(), "lembretes", lembretesAfetados))
            .getResultList();
    Instant agora = agoraDoBanco();
    for (UUID id : cancelar) descartar(id, agora);
    outbox.esquecerIntencoesDeAviso(cancelar);
    outbox.esquecerTitular("push:" + conta.valor());
    dml(
        "delete from lembrete_conversa_cobertura where destino = :conta",
        Map.of("conta", conta.valor()));
    dml("delete from lembrete_conversa_dia where destino = :conta", Map.of("conta", conta.valor()));
    dml(
        "delete from aviso_conversa_cadencia where destino = :conta",
        Map.of("conta", conta.valor()));
    // Intenções do parceiro ligadas às mensagens desta conta também saem antes do chat -650.
    dml(
        """
        delete from aviso_conversa_intencao where destino = :conta
          or conexao_id in (select id from conexao where :conta in (conta_menor,conta_maior))
        """,
        Map.of("conta", conta.valor()));
  }

  @Override
  public boolean reservarLembrete(
      UUID destinoId, List<PendenciaDoAviso> pendencias, LocalDate dia, Instant agoraInformado) {
    ContaId destino = new ContaId(destinoId);
    if (pendencias.isEmpty()) return false;
    List<UUID> conexoes = pendencias.stream().map(PendenciaDoAviso::conexaoId).distinct().toList();
    travarConexoesComContas(conexoes, List.of(destino));
    Instant agora = agoraDoBanco();
    if (!dia.equals(agora.atZone(FUSO).toLocalDate())
        || silencio(agora)
        || !presenca.conectadas(List.of(destino)).isEmpty()
        || !temInscricao(destino)) return false;
    Map<UUID, String> atuais = pendenciasAtuais(destino, conexoes, agora);
    var cobertas =
        consulta(
                "select pendencia_id from lembrete_conversa_cobertura where destino = :destino",
                String.class,
                Map.of("destino", destino.valor()))
            .getResultList();
    List<PendenciaDoAviso> elegiveis =
        pendencias.stream()
            .distinct()
            .filter(p -> p.id().equals(atuais.get(p.conexaoId())) && !cobertas.contains(p.id()))
            .toList();
    if (elegiveis.isEmpty()) return false;
    UUID id = ids.novo();
    Instant limite =
        minimo(agora.plusSeconds(3600), dia.plusDays(1).atStartOfDay(FUSO).toInstant());
    exigirUma(
        dml(
            """
            insert into aviso_conversa_intencao(id,destino,tipo,criada_em,limite_em)
            values(:id,:destino,'LEMBRETE',:agora,:limite)
            """,
            Map.of("id", id, "destino", destino.valor(), "agora", agora, "limite", limite)));
    int quota =
        dml(
            """
            insert into lembrete_conversa_dia(destino,dia,intencao_id) values(:destino,:dia,:id)
            on conflict(destino,dia) do nothing
            """,
            Map.of("destino", destino.valor(), "dia", dia, "id", id));
    exigirAteUma(quota);
    if (quota == 0) {
      exigirUma(dml("delete from aviso_conversa_intencao where id = :id", Map.of("id", id)));
      return false;
    }
    for (PendenciaDoAviso p : elegiveis) {
      exigirUma(
          dml(
              """
              insert into lembrete_conversa_cobertura(destino,pendencia_id,conexao_id,intencao_id)
              values(:destino,:pendencia,:conexao,:id)
              """,
              Map.of(
                  "destino",
                  destino.valor(),
                  "pendencia",
                  p.id(),
                  "conexao",
                  p.conexaoId(),
                  "id",
                  id)));
      exigirUma(
          dml(
              """
              insert into preferencia_conversa as p(conexao_id,conta_id,lembrete_em)
              values(:conexao,:destino,:agora)
              on conflict(conexao_id,conta_id) do update set lembrete_em = excluded.lembrete_em,
                versao = p.versao + 1
              """,
              Map.of("conexao", p.conexaoId(), "destino", destino.valor(), "agora", agora)));
    }
    outbox.registrar(
        "lembrete-de-conversa", "push:" + destino.valor(), new AvisoDeConversa.Carga(id));
    return true;
  }

  @Override
  @Transactional(readOnly = true)
  public List<CandidatoDeLembrete> candidatosDeLembrete(Optional<UUID> depois, int limite) {
    if (limite < 1 || limite > 100)
      throw new IllegalArgumentException("Lote entre 1 e 100 pessoas");
    String cursor = depois.isPresent() ? " and destino > :depois" : "";
    Map<String, Object> parametros = new LinkedHashMap<>();
    parametros.put("limite", limite);
    depois.ifPresent(c -> parametros.put("depois", c));
    List<UUID> destinos =
        consulta(
                """
                select destino from (select conta_menor as destino from conexao where desfeita_em is null
                  union select conta_maior from conexao where desfeita_em is null) contas
                where true
                """
                    + cursor
                    + " order by destino limit :limite",
                UUID.class,
                parametros)
            .getResultList();
    if (destinos.isEmpty()) return List.of();
    Map<ContaId, List<PendenciaDoAviso>> agrupadas = new LinkedHashMap<>();
    destinos.forEach(id -> agrupadas.put(new ContaId(id), new ArrayList<>()));
    String fonte =
        sqlDasPendencias().replace("c.id in (:conexoes) and ", "").replace(":destino", "alvo.id");
    var linhas =
        consulta(
                "select alvo.id as destino,pendencias.* from conta alvo cross join lateral ("
                    + fonte
                    + ") pendencias where alvo.id in (:destinos) order by alvo.id,pendencias.conexao_id",
                Object[].class,
                Map.of("destinos", destinos, "agora", agoraDoBanco()))
            .addScalar("destino", UUID.class)
            .addScalar("conexao_id", UUID.class)
            .addScalar("pendencia", String.class)
            .getResultList();
    for (Object[] linha : linhas)
      agrupadas
          .get(new ContaId((UUID) linha[0]))
          .add(new PendenciaDoAviso((UUID) linha[1], (String) linha[2]));
    List<CandidatoDeLembrete> resultado =
        agrupadas.entrySet().stream()
            .map(e -> new CandidatoDeLembrete(e.getKey().valor(), List.copyOf(e.getValue())))
            .toList();
    return List.copyOf(resultado);
  }

  @Transactional(readOnly = true)
  List<UUID> naoTerminaisDepois(@Nullable UUID depois, int limite) {
    Map<String, Object> parametros = new LinkedHashMap<>();
    parametros.put("limite", limite);
    if (depois != null) parametros.put("depois", depois);
    return consulta(
            "select id from aviso_conversa_intencao where estado in ('PENDENTE','RESERVADO')"
                + (depois == null ? "" : " and id > :depois")
                + " order by id limit :limite",
            UUID.class,
            parametros)
        .getResultList();
  }

  void revisarParaRetencao(UUID id) {
    Optional<Intencao> atual = travarContexto(id);
    Instant agora = agoraDoBanco();
    if (atual.isEmpty()) return;
    Intencao i = atual.get();
    boolean temFila =
        consulta(
                """
                select exists(select 1 from outbox where tipo in ('aviso-de-conversa','lembrete-de-conversa')
                  and carga is not null and carga ->> 'intencaoId' = :id)
                """,
                Boolean.class,
                Map.of("id", id.toString()))
            .getSingleResult();
    if (!temFila || !elegivel(i, agora)) descartar(id, agora);
  }

  int apagarTerminais(Instant limite) {
    return dml(
        """
        delete from aviso_conversa_intencao where id in
          (select id from aviso_conversa_intencao where terminal_em < :limite
            order by terminal_em,id limit 1000 for update skip locked)
        """,
        Map.of("limite", limite));
  }

  int apagarCotasAntigas(LocalDate limite) {
    return dml(
        """
        delete from lembrete_conversa_dia where (destino,dia) in
          (select destino,dia from lembrete_conversa_dia where dia < :limite
            order by dia,destino limit 1000 for update skip locked)
        """,
        Map.of("limite", limite));
  }

  int apagarCoberturasResolvidas() {
    // O ID de uma pendência respondida nunca volta a ser o mesmo. Sem apagar coberturas vivas
    // apenas porque sua intenção terminou/foi coletada: isso lembraria de novo após um reinício.
    return dml(
        """
        delete from lembrete_conversa_cobertura where (destino,pendencia_id) in (
          select co.destino,co.pendencia_id from lembrete_conversa_cobertura co
          left join conexao c on c.id = co.conexao_id
          where c.id is null or c.desfeita_em is not null
            or (co.pendencia_id like 'P:%' and exists(select 1 from mensagem_conexao m
              where m.conexao_id = co.conexao_id))
            or (co.pendencia_id like 'R:%' and exists(select 1 from mensagem_conexao primeira
              join mensagem_conexao minha on minha.conexao_id = primeira.conexao_id
                and minha.autor = co.destino and minha.seq > primeira.seq
              where primeira.id::text = split_part(co.pendencia_id,':',3)))
          order by co.destino,co.pendencia_id limit 1000 for update of co skip locked)
        """,
        Map.of());
  }

  @Transactional(readOnly = true)
  long contarTerminais(Instant limite) {
    return consulta(
            "select count(*) from aviso_conversa_intencao where terminal_em < :limite",
            Long.class,
            Map.of("limite", limite))
        .getSingleResult();
  }

  private Optional<Intencao> travarContexto(UUID id) {
    Optional<Intencao> preliminar = intencao(id, false);
    if (preliminar.isEmpty() || preliminar.get().terminal()) return Optional.empty();
    Intencao i = preliminar.get();
    List<UUID> conexoes =
        i.conexao() == null
            ? consulta(
                    """
                    select conexao_id from lembrete_conversa_cobertura
                    where intencao_id = :id and conexao_id is not null order by conexao_id
                    """,
                    UUID.class,
                    Map.of("id", id))
                .getResultList()
            : List.of(i.conexao());
    travarConexoesComContas(conexoes, List.of(i.destino()));
    return intencao(id, true);
  }

  private void travarConexoesComContas(Collection<UUID> conexoes, Collection<ContaId> extras) {
    List<ContaId> contas = new ArrayList<>(extras);
    if (!conexoes.isEmpty()) {
      List<UUID> participantes =
          consulta(
                  """
                  select conta_menor from conexao where id in (:ids)
                  union select conta_maior from conexao where id in (:ids)
                  """,
                  UUID.class,
                  Map.of("ids", conexoes))
              .getResultList();
      participantes.forEach(id -> contas.add(new ContaId(id)));
    }
    guardas.travar(contas);
    if (!conexoes.isEmpty())
      consulta(
              "select id from conexao where id in (:ids) order by id for update",
              UUID.class,
              Map.of("ids", conexoes))
          .getResultList();
  }

  private boolean elegivel(Intencao i, Instant agora) {
    if (!agora.isBefore(i.limite())
        || silencio(agora)
        || !temInscricao(i.destino())
        || !presenca.conectadas(List.of(i.destino())).isEmpty()) return false;
    if (i.tipo() == TipoDeAviso.CHAMADA) {
      if (i.chamada() == null || i.conexao() == null || autorizacaoChamada == null) {
        return false;
      }
      long contextoOk =
          consulta(
                  "select count(*) " + CONTEXTO_ELEGIVEL,
                  Long.class,
                  Map.of("destino", i.destino().valor(), "conexao", i.conexao()))
              .getSingleResult();
      if (contextoOk != 1) {
        return false;
      }
      return autorizacaoChamada.permite(
          new AutorizacaoDeAvisoDeChamada.Referencia(
              i.chamada(), i.conexao(), i.destino().valor(), i.limite()),
          agora);
    }
    if (i.tipo() == TipoDeAviso.LEMBRETE) {
      List<Object[]> coberturas =
          consulta(
                  """
                  select conexao_id,pendencia_id from lembrete_conversa_cobertura
                  where intencao_id = :id order by conexao_id
                  """,
                  Object[].class,
                  Map.of("id", i.id()))
              .getResultList();
      List<UUID> fontes =
          coberturas.stream().map(l -> (UUID) l[0]).filter(java.util.Objects::nonNull).toList();
      Map<UUID, String> atuais = pendenciasAtuais(i.destino(), fontes, agora);
      List<String> remover = new ArrayList<>();
      int restantes = 0;
      for (Object[] linha : coberturas) {
        String pendencia = (String) linha[1];
        if (pendencia.equals(atuais.get((UUID) linha[0]))) restantes++;
        else remover.add(pendencia);
      }
      if (!remover.isEmpty()) retirarCoberturas(i.destino(), remover);

      return restantes > 0;
    }
    if (!agora.isBefore(i.criada().plusSeconds(3600))) return false;
    String sql =
        "select count(*) "
            + CONTEXTO_ELEGIVEL
            + """
            and exists(select 1 from mensagem_conexao m where m.id = :mensagem
              and m.conexao_id = c.id and m.autor <> :destino
              and m.seq > coalesce((select l.ultima_lida_seq from leitura_conexao l
                where l.conexao_id = c.id and l.conta_id = :destino),0))
            """;
    return consulta(
                sql,
                Long.class,
                Map.of(
                    "destino",
                    i.destino().valor(),
                    "conexao",
                    i.conexao(),
                    "mensagem",
                    i.mensagem()))
            .getSingleResult()
        == 1;
  }

  private boolean temInscricao(ContaId destino) {
    return consulta(
            "select exists(select 1 from push_inscricao where conta_id = :destino)",
            Boolean.class,
            Map.of("destino", destino.valor()))
        .getSingleResult();
  }

  private static String sqlDasPendencias() {
    return PENDENCIA
        .replace("select case", "select c.id as conexao_id,case")
        .replace("end\n", "end as pendencia\n")
        .replace("c.id = :conexao", "c.id in (:conexoes)");
  }

  private Map<UUID, String> pendenciasAtuais(
      ContaId destino, Collection<UUID> conexoes, Instant agora) {
    if (conexoes.isEmpty()) return Map.of();
    var linhas =
        consulta(
                sqlDasPendencias(),
                Object[].class,
                Map.of("destino", destino.valor(), "conexoes", conexoes, "agora", agora))
            .addScalar("conexao_id", UUID.class)
            .addScalar("pendencia", String.class)
            .getResultList();
    Map<UUID, String> resultado = new LinkedHashMap<>();
    for (Object[] linha : linhas) resultado.put((UUID) linha[0], (String) linha[1]);
    return resultado;
  }

  private Optional<Intencao> intencao(UUID id, boolean travar) {
    NativeQuery<Object[]> query =
        consulta(
            "select "
                + COLUNAS
                + " from aviso_conversa_intencao where id = :id"
                + (travar ? " for update" : ""),
            Object[].class,
            Map.of("id", id));
    query
        .addScalar("id", UUID.class)
        .addScalar("destino", UUID.class)
        .addScalar("conexao_id", UUID.class)
        .addScalar("mensagem_id", UUID.class)
        .addScalar("chamada_id", UUID.class)
        .addScalar("tipo", String.class)
        .addScalar("estado", String.class)
        .addScalar("claim_token", UUID.class)
        .addScalar("claim_ate", Instant.class)
        .addScalar("limite_em", Instant.class)
        .addScalar("tentativa_id", UUID.class)
        .addScalar("tentativa_valida_ate", Instant.class)
        .addScalar("criada_em", Instant.class);
    return query.getResultList().stream()
        .findFirst()
        .map(l ->
            new Intencao(
                (UUID) l[0],
                new ContaId((UUID) l[1]),
                (UUID) l[2],
                (UUID) l[3],
                (UUID) l[4],
                TipoDeAviso.valueOf((String) l[5]),
                (String) l[6],
                (UUID) l[7],
                (Instant) l[8],
                (Instant) l[9],
                (UUID) l[10],
                (Instant) l[11],
                (Instant) l[12]));
  }

  private void descartar(UUID id, Instant agora) {
    int alteradas =
        dml(
            """
            update aviso_conversa_intencao set estado = 'DESCARTADO',claim_token = null,claim_ate = null,
              terminal_em = :agora,versao = versao + 1 where id = :id and estado in ('PENDENTE','RESERVADO')
            """,
            Map.of("id", id, "agora", agora));
    exigirAteUma(alteradas);
    // Sem autorização, a associação cancelada pode ser tentada em outro dia. Uma pendência já
    // autorizada conserva sua memória, mesmo sem associação ativa ao agregado descartado.
    dml(
        "delete from lembrete_conversa_cobertura where intencao_id = :id and autorizada_em is null",
        Map.of("id", id));
    dml(
        """
        update lembrete_conversa_cobertura set intencao_id = null,versao = versao + 1
        where intencao_id = :id and autorizada_em is not null
        """,
        Map.of("id", id));
    outbox.esquecerIntencoesDeAviso(List.of(id));
  }

  private void retirarCoberturas(ContaId destino, List<String> pendencias) {
    Map<String, Object> parametros = Map.of("destino", destino.valor(), "pendencias", pendencias);
    int apagadas =
        dml(
            """
            delete from lembrete_conversa_cobertura where destino = :destino
              and pendencia_id in (:pendencias) and autorizada_em is null
            """,
            parametros);
    int desassociadas =
        dml(
            """
            update lembrete_conversa_cobertura set intencao_id = null,versao = versao + 1
            where destino = :destino and pendencia_id in (:pendencias)
              and autorizada_em is not null and intencao_id is not null
            """,
            parametros);
    if (apagadas + desassociadas != pendencias.size())
      throw new IllegalStateException("Coberturas concorrentes divergiram");
  }

  private void liberarClaim(UUID id, UUID token) {
    exigirUma(
        dml(
            """
            update aviso_conversa_intencao set estado = 'PENDENTE',claim_token = null,claim_ate = null,
              versao = versao + 1 where id = :id and estado = 'RESERVADO' and claim_token = :token
            """,
            Map.of("id", id, "token", token)));
  }

  private int dml(String sql, Map<String, ?> parametros) {
    entidades.flush();
    var query = entidades.createNativeQuery(sql);
    parametros.forEach(query::setParameter);
    int linhas = query.executeUpdate();
    entidades.clear();
    if (linhas < 0) throw new IllegalStateException("DML sem contagem de linhas");
    return linhas;
  }

  private <T> NativeQuery<T> consulta(String sql, Class<T> tipo, Map<String, ?> parametros) {
    entidades.flush();
    NativeQuery<T> query = entidades.unwrap(Session.class).createNativeQuery(sql, tipo);
    parametros.forEach(query::setParameter);
    return query;
  }

  private static void exigirUma(int linhas) {
    if (linhas != 1) throw new IllegalStateException("DML esperava exatamente uma linha");
  }

  private static void exigirAteUma(int linhas) {
    if (linhas < 0 || linhas > 1) throw new IllegalStateException("DML afetou mais de uma linha");
  }

  static boolean silencio(Instant agora) {
    LocalTime hora = agora.atZone(FUSO).toLocalTime();
    return hora.isBefore(LocalTime.of(8, 0)) || !hora.isBefore(LocalTime.of(22, 0));
  }

  private static Instant minimo(Instant... instantes) {
    return List.of(instantes).stream().min(Instant::compareTo).orElseThrow();
  }

  private static ClaimDeAviso claim(SituacaoDoClaim situacao) {
    return new ClaimDeAviso(situacao, Optional.empty());
  }

  private static DespachoDeAviso terminal() {
    return new DespachoDeAviso(
        SituacaoDoDespacho.TERMINAL, Optional.empty(), Optional.empty(), Optional.empty());
  }

  private record Intencao(
      UUID id,
      ContaId destino,
      @Nullable UUID conexao,
      @Nullable UUID mensagem,
      @Nullable UUID chamada,
      TipoDeAviso tipo,
      String estado,
      @Nullable UUID token,
      @Nullable Instant claimAte,
      Instant limite,
      @Nullable UUID tentativa,
      @Nullable Instant validaAte,
      Instant criada) {
    boolean terminal() {
      return estado.equals("ENVIADO") || estado.equals("DESCARTADO");
    }

    boolean claimVigente(UUID recebido, Instant agora) {
      return estado.equals("RESERVADO")
          && recebido.equals(token)
          && claimAte != null
          && agora.isBefore(claimAte)
          && agora.isBefore(limite);
    }
  }
}
