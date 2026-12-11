package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.GuardasDeContas;
import bipotheking.net.duora.voz.ClienteDeVoz;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.EstadoDaChamada;
import bipotheking.net.duora.voz.ParticipantesDaVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import bipotheking.net.duora.voz.dominio.AcaoDaChamada;
import bipotheking.net.duora.voz.dominio.Chamada;
import bipotheking.net.duora.voz.dominio.RegrasDeChamada;
import bipotheking.net.duora.voz.dominio.RegrasDeChamada.Recusa;
import bipotheking.net.duora.voz.dominio.RepositorioDeChamadas;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.hibernate.Session;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Adaptador JPA exclusivo de {@code chamada_voz} e {@code ocupacao_voz}. Usa barreiras de contas,
 * travas em ordem determinística ({@code ocupacao_voz -> chamada_voz}), {@code @Version}, {@code
 * persist} explícito e hora compartilhada do PostgreSQL.
 */
@Repository
class RepositorioDeChamadasJpa implements RepositorioDeChamadas {

  private final EntityManager entityManager;
  private final HoraDaVozPostgres hora;
  private final GuardasDeContas guardas;
  private final GeradorDeIds ids;
  private final TransactionTemplate transacao;
  private final ObjectProvider<CoordenacaoDeAvisos> avisos;

  RepositorioDeChamadasJpa(
      EntityManager entityManager,
      HoraDaVozPostgres hora,
      GuardasDeContas guardas,
      GeradorDeIds ids,
      TransactionTemplate transacao,
      ObjectProvider<CoordenacaoDeAvisos> avisos) {
    this.entityManager = entityManager;
    this.hora = hora;
    this.guardas = guardas;
    this.ids = ids;
    this.transacao = transacao;
    this.avisos = avisos;
  }

  @Override
  @Transactional
  public Chamada abrir(
      ContextoDeVoz contexto,
      ParticipantesDaVoz participantes,
      ContaId iniciador,
      ClienteDeVoz cliente) {
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(participantes, "participantes");
    Objects.requireNonNull(iniciador, "iniciador");
    Objects.requireNonNull(cliente, "cliente");
    if (!participantes.contem(iniciador)) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }

    ParDeContas par = participantes.par();
    guardas.travar(List.of(par.menor(), par.maior()));
    entityManager.flush();

    Set<UUID> contasParaTravar = coletarContasEnvolvidasPreliminar(par, contexto);
    List<OcupacaoDeVozEntity> ocupacoesTravadas = travarOcupacoesPorContas(contasParaTravar);
    Set<UUID> chamadasEncontradas = new LinkedHashSet<>();
    for (OcupacaoDeVozEntity ocupacao : ocupacoesTravadas) {
      chamadasEncontradas.add(ocupacao.chamadaId());
    }
    List<ChamadaEntity> chamadasTravadas = travarChamadasVivas(contexto, chamadasEncontradas);
    Instant agora = hora.agora();

    Map<UUID, Map<UUID, OcupacaoDeVozEntity>> ocupacoesPorChamada =
        agruparPorChamada(ocupacoesTravadas);
    List<ChamadaEntity> vivas = new ArrayList<>();
    Set<UUID> contasOcupadasVivas = new LinkedHashSet<>();

    for (ChamadaEntity entity : chamadasTravadas) {
      Map<UUID, OcupacaoDeVozEntity> ocs = ocupacoesPorChamada.getOrDefault(entity.id(), Map.of());
      Chamada dominio = entity.paraDominio(ocs.get(entity.contaA()), ocs.get(entity.contaB()));
      if (RegrasDeChamada.expirada(dominio, agora)) {
        expirarChamadaTravada(entity.id(), entity.versaoAtual(), agora);
      } else {
        vivas.add(entity);
        ocs.keySet().forEach(contasOcupadasVivas::add);
      }
    }

    Optional<ChamadaEntity> noMesmoContexto =
        vivas.stream()
            .filter(c -> c.paraDominio(null, null).contexto().equals(contexto))
            .findFirst();
    if (noMesmoContexto.isPresent()) {
      ChamadaEntity existente = noMesmoContexto.get();
      Map<UUID, OcupacaoDeVozEntity> ocs =
          ocupacoesPorChamada.getOrDefault(existente.id(), Map.of());
      Chamada atual =
          existente.paraDominio(ocs.get(existente.contaA()), ocs.get(existente.contaB()));
      if (!atual.participantes().equals(participantes)) {
        throw Recusa.VOZ_INDISPONIVEL.erro();
      }
      if (contexto.tipo() == TipoDeContexto.ENCONTRO) {
        OcupacaoDeVozEntity ocSolicitante = ocs.get(iniciador.valor());
        if (ocSolicitante != null && ocSolicitante.paraDominio().dono().isEmpty()) {
          Instant novoVence = agora.plus(RegrasDeChamada.DURACAO_LEASE);
          exigirUma(
              dml(
                  """
                  update ocupacao_voz
                  set sessao_id = :sessao, cliente_id = :cliente, vence_em = :vence,
                      microfone = false, versao = versao + 1
                  where conta_id = :conta and chamada_id = :chamada
                    and sessao_id is null and vence_em > :agora and versao = :versao
                  """,
                  Map.of(
                      "sessao",
                      cliente.sessaoId(),
                      "cliente",
                      cliente.clienteId(),
                      "vence",
                      novoVence,
                      "conta",
                      iniciador.valor(),
                      "chamada",
                      existente.id(),
                      "agora",
                      agora,
                      "versao",
                      ocSolicitante.versaoAtual())));
          exigirUma(
              dml(
                  """
                  update chamada_voz
                  set negociacao = negociacao + 1, versao = versao + 1
                  where id = :id and estado = 'ATIVA' and encerrada_em is null and versao = :versao
                  """,
                  Map.of("id", existente.id(), "versao", existente.versaoAtual())));
          return carregarPorId(existente.id())
              .orElseThrow(() -> new IllegalStateException("Chamada reivindicada ausente"));
        }
      }
      return atual;
    }

    if (contasOcupadasVivas.contains(par.menor().valor())
        || contasOcupadasVivas.contains(par.maior().valor())) {
      throw Recusa.VOZ_INDISPONIVEL.erro();
    }

    UUID novoId = ids.novo();
    EstadoDaChamada estadoInicial =
        contexto.tipo() == TipoDeContexto.CONEXAO ? EstadoDaChamada.TOCANDO : EstadoDaChamada.ATIVA;
    @Nullable Instant toqueAte =
        contexto.tipo() == TipoDeContexto.CONEXAO
            ? agora.plus(RegrasDeChamada.DURACAO_TOQUE)
            : null;
    Instant venceIniciador = agora.plus(RegrasDeChamada.DURACAO_LEASE);
    Instant venceOutro =
        contexto.tipo() == TipoDeContexto.CONEXAO
            ? Objects.requireNonNull(toqueAte)
            : agora.plus(RegrasDeChamada.DURACAO_LEASE);

    ChamadaEntity nova =
        new ChamadaEntity(
            novoId, contexto, participantes, iniciador, estadoInicial, agora, toqueAte, 0L);
    OcupacaoDeVozEntity ocA =
        new OcupacaoDeVozEntity(
            par.menor(),
            novoId,
            par.menor().equals(iniciador) ? cliente : null,
            par.menor().equals(iniciador) ? venceIniciador : venceOutro,
            false);
    OcupacaoDeVozEntity ocB =
        new OcupacaoDeVozEntity(
            par.maior(),
            novoId,
            par.maior().equals(iniciador) ? cliente : null,
            par.maior().equals(iniciador) ? venceIniciador : venceOutro,
            false);

    entityManager.persist(nova);
    entityManager.persist(ocA);
    entityManager.persist(ocB);
    entityManager.flush();
    return nova.paraDominio(ocA, ocB);
  }

  @Override
  @Transactional
  public Chamada atualizar(
      UUID chamadaId, ContaId conta, ClienteDeVoz cliente, long negociacao, AcaoDaChamada acao) {
    Objects.requireNonNull(chamadaId, "chamadaId");
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(cliente, "cliente");
    Objects.requireNonNull(acao, "acao");

    entityManager.flush();
    Map<UUID, OcupacaoDeVozEntity> ocs = travarOcupacoesDaChamada(chamadaId);
    ChamadaEntity entity = travarChamadaPorId(chamadaId);
    if (entity == null) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    Instant agora = hora.agora();
    Chamada atual = entity.paraDominio(ocs.get(entity.contaA()), ocs.get(entity.contaB()));
    if (!atual.participantes().contem(conta) || RegrasDeChamada.expirada(atual, agora)) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    // Quem desliga no meio de uma retomada ainda não viu a negociação nova, e o pedido vale assim
    // mesmo.
    if (acao != AcaoDaChamada.ENCERRAR && atual.negociacao() != negociacao) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }

    OcupacaoDeVozEntity minhaEntity = ocs.get(conta.valor());
    if (minhaEntity == null) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    Chamada.Ocupacao minha = minhaEntity.paraDominio();

    switch (acao) {
      case ACEITAR -> aceitar(atual, entity, conta, cliente, minhaEntity, agora);
      case RECUSAR -> recusar(atual, entity, conta, agora);
      case ENCERRAR -> encerrar(atual, entity, cliente, minha, agora);
      case BATIMENTO -> batimento(entity, conta, cliente, minhaEntity, minha, agora);
      case MICROFONE_LIGADO, MICROFONE_DESLIGADO ->
          alternarMicrofone(atual, entity, conta, cliente, minhaEntity, minha, acao, agora);
    }

    return carregarPorId(chamadaId)
        .orElseThrow(() -> new IllegalStateException("Chamada atualizada ausente"));
  }

  @Override
  @Transactional
  public Chamada retomar(UUID chamadaId, ContaId conta, ClienteDeVoz cliente, boolean substituir) {
    Objects.requireNonNull(chamadaId, "chamadaId");
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(cliente, "cliente");

    entityManager.flush();
    Map<UUID, OcupacaoDeVozEntity> ocs = travarOcupacoesDaChamada(chamadaId);
    ChamadaEntity entity = travarChamadaPorId(chamadaId);
    if (entity == null) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    Instant agora = hora.agora();
    Chamada atual = entity.paraDominio(ocs.get(entity.contaA()), ocs.get(entity.contaB()));
    if (!atual.participantes().contem(conta) || RegrasDeChamada.expirada(atual, agora)) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }

    OcupacaoDeVozEntity minhaEntity = ocs.get(conta.valor());
    if (minhaEntity == null) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    Chamada.Ocupacao minha = minhaEntity.paraDominio();
    if (minha.dono().isEmpty()) {
      throw Recusa.ACAO_INVALIDA.erro();
    }
    if (!minha.dono().get().equals(cliente) && !substituir) {
      throw Recusa.VOZ_INDISPONIVEL.erro();
    }

    Instant novoVence = agora.plus(RegrasDeChamada.DURACAO_LEASE);
    if (substituir) {
      exigirUma(
          dml(
              """
              update ocupacao_voz
              set sessao_id = :sessao, cliente_id = :cliente, vence_em = :vence,
                  microfone = false, versao = versao + 1
              where conta_id = :conta and chamada_id = :chamada
                and sessao_id is not null and vence_em > :agora and versao = :versao
              """,
              Map.of(
                  "sessao",
                  cliente.sessaoId(),
                  "cliente",
                  cliente.clienteId(),
                  "vence",
                  novoVence,
                  "conta",
                  conta.valor(),
                  "chamada",
                  chamadaId,
                  "agora",
                  agora,
                  "versao",
                  minhaEntity.versaoAtual())));
    } else {
      exigirUma(
          dml(
              """
              update ocupacao_voz
              set vence_em = :vence, microfone = false, versao = versao + 1
              where conta_id = :conta and chamada_id = :chamada
                and sessao_id = :sessao and cliente_id = :cliente
                and vence_em > :agora and versao = :versao
              """,
              Map.of(
                  "vence",
                  novoVence,
                  "conta",
                  conta.valor(),
                  "chamada",
                  chamadaId,
                  "sessao",
                  cliente.sessaoId(),
                  "cliente",
                  cliente.clienteId(),
                  "agora",
                  agora,
                  "versao",
                  minhaEntity.versaoAtual())));
    }
    exigirUma(
        dml(
            """
            update chamada_voz
            set negociacao = negociacao + 1, versao = versao + 1
            where id = :id and estado in ('TOCANDO', 'ATIVA') and encerrada_em is null
              and (estado <> 'TOCANDO' or toque_ate > :agora) and versao = :versao
            """,
            Map.of("id", chamadaId, "agora", agora, "versao", entity.versaoAtual())));
    return carregarPorId(chamadaId)
        .orElseThrow(() -> new IllegalStateException("Chamada retomada ausente"));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Chamada> atualDe(ContaId conta) {
    Objects.requireNonNull(conta, "conta");
    List<UUID> chamadas =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                "select chamada_id from ocupacao_voz where conta_id = :conta", UUID.class)
            .setParameter("conta", conta.valor())
            .getResultList();
    if (chamadas.isEmpty()) {
      return Optional.empty();
    }
    UUID chamadaId = chamadas.getFirst();
    Optional<Chamada> carregada = carregarPorId(chamadaId);
    Instant agora = hora.agora();
    return carregada.filter(c -> !RegrasDeChamada.expirada(c, agora));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Chamada> porId(UUID chamadaId) {
    Objects.requireNonNull(chamadaId, "chamadaId");
    return carregarPorId(chamadaId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Chamada> ativaNoContexto(ContextoDeVoz contexto) {
    Objects.requireNonNull(contexto, "contexto");
    List<UUID> idsEncontrados =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                """
                select id from chamada_voz
                where contexto_tipo = :tipo and contexto_id = :cid and encerrada_em is null
                """,
                UUID.class)
            .setParameter("tipo", contexto.tipo().name())
            .setParameter("cid", contexto.id())
            .getResultList();
    if (idsEncontrados.isEmpty()) {
      return Optional.empty();
    }
    Optional<Chamada> carregada = carregarPorId(idsEncontrados.getFirst());
    Instant agora = hora.agora();
    return carregada.filter(c -> !RegrasDeChamada.expirada(c, agora));
  }

  @Override
  @Transactional
  public Chamada exigirDonoParaSinal(
      UUID chamadaId, ContaId conta, ClienteDeVoz cliente, long negociacao) {
    Objects.requireNonNull(chamadaId, "chamadaId");
    Objects.requireNonNull(conta, "conta");
    Objects.requireNonNull(cliente, "cliente");

    entityManager.flush();
    Map<UUID, OcupacaoDeVozEntity> ocs = travarOcupacoesDaChamada(chamadaId);
    ChamadaEntity entity = travarChamadaPorId(chamadaId);
    if (entity == null) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    Instant agora = hora.agora();
    Chamada atual = entity.paraDominio(ocs.get(entity.contaA()), ocs.get(entity.contaB()));
    if (!atual.participantes().contem(conta)
        || RegrasDeChamada.expirada(atual, agora)
        || atual.negociacao() != negociacao) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    if (atual.estado() != EstadoDaChamada.ATIVA) {
      throw Recusa.ACAO_INVALIDA.erro();
    }
    OcupacaoDeVozEntity minhaEntity = ocs.get(conta.valor());
    if (minhaEntity == null) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
    Chamada.Ocupacao minha = minhaEntity.paraDominio();
    if (minha.dono().isEmpty() || !minha.dono().get().equals(cliente)) {
      throw Recusa.VOZ_INDISPONIVEL.erro();
    }
    return atual;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public List<Chamada> encerrarLoteJaAutorizado(
      Collection<ContextoDeVoz> contextos, Collection<ContaId> contas) {
    Objects.requireNonNull(contextos, "contextos");
    Objects.requireNonNull(contas, "contas");
    if (contextos.isEmpty() && contas.isEmpty()) {
      return List.of();
    }
    entityManager.flush();

    Set<UUID> candidatas = new LinkedHashSet<>();
    List<String> encontrosIds =
        contextos.stream()
            .filter(c -> c.tipo() == TipoDeContexto.ENCONTRO)
            .map(ContextoDeVoz::id)
            .distinct()
            .toList();
    List<String> conexoesIds =
        contextos.stream()
            .filter(c -> c.tipo() == TipoDeContexto.CONEXAO)
            .map(ContextoDeVoz::id)
            .distinct()
            .toList();
    if (!encontrosIds.isEmpty()) {
      candidatas.addAll(
          entityManager
              .unwrap(Session.class)
              .createNativeQuery(
                  """
                  select id from chamada_voz
                  where contexto_tipo = 'ENCONTRO' and contexto_id in (:ids) and encerrada_em is null
                  """,
                  UUID.class)
              .setParameter("ids", encontrosIds)
              .getResultList());
    }
    if (!conexoesIds.isEmpty()) {
      candidatas.addAll(
          entityManager
              .unwrap(Session.class)
              .createNativeQuery(
                  """
                  select id from chamada_voz
                  where contexto_tipo = 'CONEXAO' and contexto_id in (:ids) and encerrada_em is null
                  """,
                  UUID.class)
              .setParameter("ids", conexoesIds)
              .getResultList());
    }
    List<UUID> contasUuid = contas.stream().map(ContaId::valor).distinct().toList();
    if (!contasUuid.isEmpty()) {
      candidatas.addAll(
          entityManager
              .unwrap(Session.class)
              .createNativeQuery(
                  "select chamada_id from ocupacao_voz where conta_id in (:contas)", UUID.class)
              .setParameter("contas", contasUuid)
              .getResultList());
      candidatas.addAll(
          entityManager
              .unwrap(Session.class)
              .createNativeQuery(
                  """
                  select id from chamada_voz
                  where encerrada_em is null and (conta_a in (:contas) or conta_b in (:contas))
                  """,
                  UUID.class)
              .setParameter("contas", contasUuid)
              .getResultList());
    }
    if (candidatas.isEmpty()) {
      return List.of();
    }

    // Fase 1: reunir e travar todas as ocupações do lote em ordem UUID sem sinal do PostgreSQL.
    List<OcupacaoDeVozEntity> ocupacoesTravadas;
    if (contasUuid.isEmpty()) {
      ocupacoesTravadas =
          entityManager
              .unwrap(Session.class)
              .createNativeQuery(
                  "select * from ocupacao_voz where chamada_id in (:chamadas) order by conta_id for update",
                  OcupacaoDeVozEntity.class)
              .addSynchronizedEntityClass(OcupacaoDeVozEntity.class)
              .setParameter("chamadas", candidatas)
              .getResultList();
    } else {
      ocupacoesTravadas =
          entityManager
              .unwrap(Session.class)
              .createNativeQuery(
                  """
                  select * from ocupacao_voz
                  where chamada_id in (:chamadas) or conta_id in (:contas)
                  order by conta_id for update
                  """,
                  OcupacaoDeVozEntity.class)
              .addSynchronizedEntityClass(OcupacaoDeVozEntity.class)
              .setParameter("chamadas", candidatas)
              .setParameter("contas", contasUuid)
              .getResultList();
    }

    Set<UUID> chamadasParaTravar = new LinkedHashSet<>(candidatas);
    for (OcupacaoDeVozEntity oc : ocupacoesTravadas) {
      chamadasParaTravar.add(oc.chamadaId());
    }

    // Fase 2: travar todas as chamadas do lote em ordem UUID determinística.
    List<ChamadaEntity> chamadasTravadas =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                """
                select * from chamada_voz
                where id in (:ids) and encerrada_em is null
                order by id for update
                """,
                ChamadaEntity.class)
            .addSynchronizedEntityClass(ChamadaEntity.class)
            .setParameter("ids", chamadasParaTravar)
            .getResultList();

    if (chamadasTravadas.isEmpty()) {
      return List.of();
    }

    // Fase 3: encerrar todas as chamadas e remover todas as ocupações antes de qualquer intenção.
    Instant agora = hora.agora();
    List<UUID> encerradasIds = new ArrayList<>();
    for (ChamadaEntity entity : chamadasTravadas) {
      if (!entity.paraDominio(null, null).estado().terminal()) {
        int linhas =
            dml(
                """
                update chamada_voz
                set estado = 'ENCERRADA', encerrada_em = :agora,
                    negociacao = negociacao + 1, versao = versao + 1
                where id = :id and encerrada_em is null and versao = :versao
                """,
                Map.of("id", entity.id(), "agora", agora, "versao", entity.versaoAtual()));
        exigirUma(linhas);
        encerradasIds.add(entity.id());
      }
    }
    if (encerradasIds.isEmpty()) {
      return List.of();
    }
    dml(
        "delete from ocupacao_voz where chamada_id in (:chamadas)",
        Map.of("chamadas", encerradasIds));

    List<Chamada> fechadas = new ArrayList<>(encerradasIds.size());
    for (UUID id : encerradasIds) {
      carregarPorId(id).ifPresent(fechadas::add);
    }
    return List.copyOf(fechadas);
  }

  @Override
  @Transactional
  public int encerrarContexto(ContextoDeVoz contexto) {
    Objects.requireNonNull(contexto, "contexto");
    entityManager.flush();
    List<UUID> candidatas =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                """
                select id from chamada_voz
                where contexto_tipo = :tipo and contexto_id = :cid and encerrada_em is null
                """,
                UUID.class)
            .setParameter("tipo", contexto.tipo().name())
            .setParameter("cid", contexto.id())
            .getResultList();
    if (candidatas.isEmpty()) {
      return 0;
    }
    UUID chamadaId = candidatas.getFirst();
    travarOcupacoesDaChamada(chamadaId);
    ChamadaEntity entity = travarChamadaPorId(chamadaId);
    if (entity == null) {
      return 0;
    }
    Chamada atual = entity.paraDominio(null, null);
    if (atual.estado().terminal()) {
      return 0;
    }
    Instant agora = hora.agora();
    int encerradas =
        dml(
            """
            update chamada_voz
            set estado = 'ENCERRADA', encerrada_em = :agora,
                negociacao = negociacao + 1, versao = versao + 1
            where id = :id and encerrada_em is null and versao = :versao
            """,
            Map.of("id", chamadaId, "agora", agora, "versao", entity.versaoAtual()));
    exigirUma(encerradas);
    dml("delete from ocupacao_voz where chamada_id = :chamada", Map.of("chamada", chamadaId));
    return 1;
  }

  @Override
  public int expirar(int limite) {
    if (limite < 1 || limite > 1000) {
      throw new IllegalArgumentException("limite de expiração deve ficar entre 1 e 1000");
    }
    Instant referencia = hora.agora();
    List<Object[]> candidatas =
        Objects.requireNonNull(
            transacao.execute(_ ->
                entityManager
                    .unwrap(Session.class)
                    .createNativeQuery(
                        """
                        select c.id, c.conta_a, c.conta_b from chamada_voz c
                        where c.encerrada_em is null
                          and ((c.estado = 'TOCANDO' and c.toque_ate <= :agora)
                            or exists (
                              select 1 from ocupacao_voz o
                              where o.chamada_id = c.id and o.vence_em <= :agora
                            ))
                        order by c.id
                        limit :limite
                        """,
                        Object[].class)
                    .addScalar("id", UUID.class)
                    .addScalar("conta_a", UUID.class)
                    .addScalar("conta_b", UUID.class)
                    .setParameter("agora", referencia)
                    .setParameter("limite", limite)
                    .getResultList()));
    int total = 0;
    for (Object[] linha : candidatas) {
      UUID id = (UUID) linha[0];
      ContaId contaA = new ContaId((UUID) linha[1]);
      ContaId contaB = new ContaId((UUID) linha[2]);
      Boolean expirou = transacao.execute(_ -> expirarUmaPorId(id, contaA, contaB));
      if (Boolean.TRUE.equals(expirou)) {
        total++;
      }
    }
    return total;
  }

  @Override
  @Transactional(readOnly = true)
  public Instant agora() {
    return hora.agora();
  }

  int apagarTerminais(Instant limite) {
    entityManager.flush();
    int apagadas =
        entityManager
            .createNativeQuery(
                """
                delete from chamada_voz where id in (
                  select id from chamada_voz where encerrada_em < :limite
                  order by encerrada_em, id limit 1000 for update skip locked
                )
                """)
            .setParameter("limite", limite)
            .executeUpdate();
    entityManager.clear();
    return apagadas;
  }

  @Transactional(readOnly = true)
  long contarTerminais(Instant limite) {
    return entityManager
        .unwrap(Session.class)
        .createNativeQuery(
            "select count(*) from chamada_voz where encerrada_em < :limite", Long.class)
        .setParameter("limite", limite)
        .getSingleResult();
  }

  private boolean expirarUmaPorId(UUID chamadaId, ContaId contaA, ContaId contaB) {
    guardas.travar(List.of(contaA, contaB));
    entityManager.flush();
    Map<UUID, OcupacaoDeVozEntity> ocs = travarOcupacoesDaChamada(chamadaId);
    ChamadaEntity entity = travarChamadaPorId(chamadaId);
    if (entity == null) {
      return false;
    }
    Instant agora = hora.agora();
    Chamada atual = entity.paraDominio(ocs.get(entity.contaA()), ocs.get(entity.contaB()));
    if (atual.estado().terminal() || !RegrasDeChamada.expirada(atual, agora)) {
      return false;
    }
    expirarChamadaTravada(chamadaId, entity.versaoAtual(), agora);
    CoordenacaoDeAvisos avisosDisponiveis = avisos.getIfAvailable();
    if (avisosDisponiveis != null) {
      avisosDisponiveis.descartarChamadas(chamadaId);
    }
    return true;
  }

  private void aceitar(
      Chamada atual,
      ChamadaEntity entity,
      ContaId conta,
      ClienteDeVoz cliente,
      OcupacaoDeVozEntity minhaEntity,
      Instant agora) {
    if (atual.contexto().tipo() != TipoDeContexto.CONEXAO
        || atual.estado() != EstadoDaChamada.TOCANDO
        || atual.iniciador().equals(conta)
        || minhaEntity.paraDominio().dono().isPresent()) {
      throw Recusa.ACAO_INVALIDA.erro();
    }
    Instant novoVence = agora.plus(RegrasDeChamada.DURACAO_LEASE);
    exigirUma(
        dml(
            """
            update ocupacao_voz
            set sessao_id = :sessao, cliente_id = :cliente, vence_em = :vence,
                microfone = false, versao = versao + 1
            where conta_id = :conta and chamada_id = :chamada
              and sessao_id is null and vence_em > :agora and versao = :versao
            """,
            Map.of(
                "sessao",
                cliente.sessaoId(),
                "cliente",
                cliente.clienteId(),
                "vence",
                novoVence,
                "conta",
                conta.valor(),
                "chamada",
                entity.id(),
                "agora",
                agora,
                "versao",
                minhaEntity.versaoAtual())));
    exigirUma(
        dml(
            """
            update chamada_voz
            set estado = 'ATIVA', negociacao = negociacao + 1, versao = versao + 1
            where id = :id and estado = 'TOCANDO' and toque_ate > :agora
              and encerrada_em is null and versao = :versao
            """,
            Map.of("id", entity.id(), "agora", agora, "versao", entity.versaoAtual())));
  }

  private void recusar(Chamada atual, ChamadaEntity entity, ContaId conta, Instant agora) {
    if (atual.contexto().tipo() != TipoDeContexto.CONEXAO
        || atual.estado() != EstadoDaChamada.TOCANDO
        || atual.iniciador().equals(conta)) {
      throw Recusa.ACAO_INVALIDA.erro();
    }
    exigirUma(
        dml(
            """
            update chamada_voz
            set estado = 'RECUSADA', encerrada_em = :agora,
                negociacao = negociacao + 1, versao = versao + 1
            where id = :id and estado = 'TOCANDO' and toque_ate > :agora
              and encerrada_em is null and versao = :versao
            """,
            Map.of("id", entity.id(), "agora", agora, "versao", entity.versaoAtual())));
    dml("delete from ocupacao_voz where chamada_id = :chamada", Map.of("chamada", entity.id()));
  }

  private void encerrar(
      Chamada atual,
      ChamadaEntity entity,
      ClienteDeVoz cliente,
      Chamada.Ocupacao minha,
      Instant agora) {
    if (minha.dono().isEmpty() || !minha.dono().get().equals(cliente)) {
      throw Recusa.VOZ_INDISPONIVEL.erro();
    }
    exigirUma(
        dml(
            """
            update chamada_voz
            set estado = 'ENCERRADA', encerrada_em = :agora,
                negociacao = negociacao + 1, versao = versao + 1
            where id = :id and estado in ('TOCANDO', 'ATIVA') and encerrada_em is null
              and (estado <> 'TOCANDO' or toque_ate > :agora) and versao = :versao
            """,
            Map.of("id", entity.id(), "agora", agora, "versao", entity.versaoAtual())));
    dml("delete from ocupacao_voz where chamada_id = :chamada", Map.of("chamada", entity.id()));
  }

  private void batimento(
      ChamadaEntity entity,
      ContaId conta,
      ClienteDeVoz cliente,
      OcupacaoDeVozEntity minhaEntity,
      Chamada.Ocupacao minha,
      Instant agora) {
    if (minha.dono().isEmpty() || !minha.dono().get().equals(cliente)) {
      throw Recusa.VOZ_INDISPONIVEL.erro();
    }
    Instant novoVence = agora.plus(RegrasDeChamada.DURACAO_LEASE);
    exigirUma(
        dml(
            """
            update ocupacao_voz
            set vence_em = :vence, versao = versao + 1
            where conta_id = :conta and chamada_id = :chamada
              and sessao_id = :sessao and cliente_id = :cliente
              and vence_em > :agora and versao = :versao
            """,
            Map.of(
                "vence",
                novoVence,
                "conta",
                conta.valor(),
                "chamada",
                entity.id(),
                "sessao",
                cliente.sessaoId(),
                "cliente",
                cliente.clienteId(),
                "agora",
                agora,
                "versao",
                minhaEntity.versaoAtual())));
  }

  private void alternarMicrofone(
      Chamada atual,
      ChamadaEntity entity,
      ContaId conta,
      ClienteDeVoz cliente,
      OcupacaoDeVozEntity minhaEntity,
      Chamada.Ocupacao minha,
      AcaoDaChamada acao,
      Instant agora) {
    if (atual.estado() != EstadoDaChamada.ATIVA) {
      throw Recusa.ACAO_INVALIDA.erro();
    }
    if (minha.dono().isEmpty() || !minha.dono().get().equals(cliente)) {
      throw Recusa.VOZ_INDISPONIVEL.erro();
    }
    boolean ligado = acao == AcaoDaChamada.MICROFONE_LIGADO;
    exigirUma(
        dml(
            """
            update ocupacao_voz
            set microfone = :ligado, versao = versao + 1
            where conta_id = :conta and chamada_id = :chamada
              and sessao_id = :sessao and cliente_id = :cliente
              and vence_em > :agora and versao = :versao
            """,
            Map.of(
                "ligado",
                ligado,
                "conta",
                conta.valor(),
                "chamada",
                entity.id(),
                "sessao",
                cliente.sessaoId(),
                "cliente",
                cliente.clienteId(),
                "agora",
                agora,
                "versao",
                minhaEntity.versaoAtual())));
    exigirUma(
        dml(
            """
            update chamada_voz
            set versao = versao + 1
            where id = :id and estado = 'ATIVA' and encerrada_em is null and versao = :versao
            """,
            Map.of("id", entity.id(), "versao", entity.versaoAtual())));
  }

  private void expirarChamadaTravada(UUID chamadaId, long versaoEsperada, Instant agora) {
    exigirUma(
        dml(
            """
            update chamada_voz
            set estado = 'EXPIRADA', encerrada_em = :agora, versao = versao + 1
            where id = :id and encerrada_em is null and versao = :versao
            """,
            Map.of("id", chamadaId, "agora", agora, "versao", versaoEsperada)));
    dml("delete from ocupacao_voz where chamada_id = :chamada", Map.of("chamada", chamadaId));
  }

  private Set<UUID> coletarContasEnvolvidasPreliminar(ParDeContas par, ContextoDeVoz contexto) {
    Set<UUID> contas = new LinkedHashSet<>();
    contas.add(par.menor().valor());
    contas.add(par.maior().valor());
    List<UUID> chamadasPreliminares =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                "select distinct chamada_id from ocupacao_voz where conta_id in (:a, :b)",
                UUID.class)
            .setParameter("a", par.menor().valor())
            .setParameter("b", par.maior().valor())
            .getResultList();
    if (!chamadasPreliminares.isEmpty()) {
      List<Object[]> pares =
          entityManager
              .unwrap(Session.class)
              .createNativeQuery(
                  "select conta_a, conta_b from chamada_voz where id in (:ids)", Object[].class)
              .addScalar("conta_a", UUID.class)
              .addScalar("conta_b", UUID.class)
              .setParameter("ids", chamadasPreliminares)
              .getResultList();
      for (Object[] linha : pares) {
        contas.add((UUID) linha[0]);
        contas.add((UUID) linha[1]);
      }
    }
    List<Object[]> doContexto =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                """
                select conta_a, conta_b from chamada_voz
                where contexto_tipo = :tipo and contexto_id = :cid and encerrada_em is null
                """,
                Object[].class)
            .addScalar("conta_a", UUID.class)
            .addScalar("conta_b", UUID.class)
            .setParameter("tipo", contexto.tipo().name())
            .setParameter("cid", contexto.id())
            .getResultList();
    for (Object[] linha : doContexto) {
      contas.add((UUID) linha[0]);
      contas.add((UUID) linha[1]);
    }
    return contas;
  }

  private List<OcupacaoDeVozEntity> travarOcupacoesPorContas(Collection<UUID> contas) {
    if (contas.isEmpty()) {
      return List.of();
    }
    return entityManager
        .unwrap(Session.class)
        .createNativeQuery(
            "select * from ocupacao_voz where conta_id in (:contas) order by conta_id for update",
            OcupacaoDeVozEntity.class)
        .addSynchronizedEntityClass(OcupacaoDeVozEntity.class)
        .setParameter("contas", contas)
        .getResultList();
  }

  private Map<UUID, OcupacaoDeVozEntity> travarOcupacoesDaChamada(UUID chamadaId) {
    List<OcupacaoDeVozEntity> lista =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                "select * from ocupacao_voz where chamada_id = :chamada order by conta_id for update",
                OcupacaoDeVozEntity.class)
            .addSynchronizedEntityClass(OcupacaoDeVozEntity.class)
            .setParameter("chamada", chamadaId)
            .getResultList();
    Map<UUID, OcupacaoDeVozEntity> mapa = new LinkedHashMap<>();
    for (OcupacaoDeVozEntity oc : lista) {
      mapa.put(oc.contaId(), oc);
    }
    return mapa;
  }

  private List<ChamadaEntity> travarChamadasVivas(
      ContextoDeVoz contexto, Set<UUID> chamadasDasOcupacoes) {
    Session session = entityManager.unwrap(Session.class);
    if (chamadasDasOcupacoes.isEmpty()) {
      return session
          .createNativeQuery(
              """
              select * from chamada_voz
              where contexto_tipo = :tipo and contexto_id = :cid and encerrada_em is null
              order by id for update
              """,
              ChamadaEntity.class)
          .addSynchronizedEntityClass(ChamadaEntity.class)
          .setParameter("tipo", contexto.tipo().name())
          .setParameter("cid", contexto.id())
          .getResultList();
    }
    return session
        .createNativeQuery(
            """
            select * from chamada_voz
            where encerrada_em is null
              and ((contexto_tipo = :tipo and contexto_id = :cid) or id in (:ids))
            order by id for update
            """,
            ChamadaEntity.class)
        .addSynchronizedEntityClass(ChamadaEntity.class)
        .setParameter("tipo", contexto.tipo().name())
        .setParameter("cid", contexto.id())
        .setParameter("ids", chamadasDasOcupacoes)
        .getResultList();
  }

  private @Nullable ChamadaEntity travarChamadaPorId(UUID id) {
    return entityManager
        .unwrap(Session.class)
        .createNativeQuery(
            "select * from chamada_voz where id = :id for update", ChamadaEntity.class)
        .addSynchronizedEntityClass(ChamadaEntity.class)
        .setParameter("id", id)
        .getResultList()
        .stream()
        .findFirst()
        .orElse(null);
  }

  private Optional<Chamada> carregarPorId(UUID id) {
    ChamadaEntity entity =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery("select * from chamada_voz where id = :id", ChamadaEntity.class)
            .addSynchronizedEntityClass(ChamadaEntity.class)
            .setParameter("id", id)
            .getResultList()
            .stream()
            .findFirst()
            .orElse(null);
    if (entity == null) {
      return Optional.empty();
    }
    List<OcupacaoDeVozEntity> ocs =
        entityManager
            .unwrap(Session.class)
            .createNativeQuery(
                "select * from ocupacao_voz where chamada_id = :chamada", OcupacaoDeVozEntity.class)
            .addSynchronizedEntityClass(OcupacaoDeVozEntity.class)
            .setParameter("chamada", id)
            .getResultList();
    Map<UUID, OcupacaoDeVozEntity> mapa = new LinkedHashMap<>();
    for (OcupacaoDeVozEntity oc : ocs) {
      mapa.put(oc.contaId(), oc);
    }
    return Optional.of(entity.paraDominio(mapa.get(entity.contaA()), mapa.get(entity.contaB())));
  }

  private static Map<UUID, Map<UUID, OcupacaoDeVozEntity>> agruparPorChamada(
      List<OcupacaoDeVozEntity> ocupacoes) {
    Map<UUID, Map<UUID, OcupacaoDeVozEntity>> agrupadas = new LinkedHashMap<>();
    for (OcupacaoDeVozEntity oc : ocupacoes) {
      agrupadas.computeIfAbsent(oc.chamadaId(), _ -> new LinkedHashMap<>()).put(oc.contaId(), oc);
    }
    return agrupadas;
  }

  private int dml(String sql, Map<String, ?> parametros) {
    entityManager.flush();
    var query = entityManager.createNativeQuery(sql);
    parametros.forEach(query::setParameter);
    int linhas = query.executeUpdate();
    entityManager.clear();
    return linhas;
  }

  private static void exigirUma(int linhas) {
    if (linhas != 1) {
      throw new IllegalStateException("Esperava exatamente 1 linha afetada, afetou " + linhas);
    }
  }
}
