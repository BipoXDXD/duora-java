package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.RepositorioDeEncontros.Origem;
import bipotheking.net.duora.encontro.RepositorioDeEncontros.Presenca;
import bipotheking.net.duora.encontro.RepositorioDeSalas.Registro;
import bipotheking.net.duora.encontro.RetratoGravado.ParticipanteGravado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoConvidado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoPresenca;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.EmAndamento;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.Encerrado;
import bipotheking.net.duora.encontro.dominio.RetratoDoEncontro;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Lugar;
import bipotheking.net.duora.game.Peca;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.CodigoSala;
import bipotheking.net.duora.web.CodigoWeb;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Fachada transacional. O PostgreSQL é a única autoridade; modelos vivem só nesta operação. */
@Component
class Encontros {
  private static final Logger LOG = LoggerFactory.getLogger(Encontros.class);
  private final RepositorioDeSalas repositorio;
  private final RepositorioDeEncontros encontrosRepo;
  private final TempoDasSalas tempo;
  private final LimitesSala limites;
  private final LimitesDoEncontro limitesDoEncontro;
  private final CatalogoDeCenarios catalogo;
  private final TransactionTemplate transacao;
  private final @Nullable TransactionTemplate transacaoIsolada;
  private final GeradorDeIds geradorDeIds;
  private final @Nullable CanalDeEventos canal;
  private final @Nullable ApplicationEventPublisher eventos;
  private final ConcurrentMap<String, Map<Assento, Boolean>> presencaObservada =
      new ConcurrentHashMap<>();

  @Autowired
  Encontros(
      RepositorioDeSalas repositorio,
      RepositorioDeEncontros encontrosRepo,
      TempoDasSalas tempo,
      LimitesSala limites,
      LimitesDoEncontro limitesDoEncontro,
      CatalogoDeCenarios catalogo,
      TransactionTemplate transacao,
      GeradorDeIds geradorDeIds,
      ObjectProvider<CanalDeEventos> canal,
      ApplicationEventPublisher eventos) {
    this(
        repositorio,
        encontrosRepo,
        tempo,
        limites,
        limitesDoEncontro,
        catalogo,
        transacao,
        geradorDeIds,
        canal.getIfAvailable(),
        eventos);
  }

  Encontros(
      RepositorioDeSalas repositorio,
      RepositorioDeEncontros encontrosRepo,
      TempoDasSalas tempo,
      LimitesSala limites,
      LimitesDoEncontro limitesDoEncontro,
      CatalogoDeCenarios catalogo,
      TransactionTemplate transacao,
      GeradorDeIds geradorDeIds) {
    this(
        repositorio,
        encontrosRepo,
        tempo,
        limites,
        limitesDoEncontro,
        catalogo,
        transacao,
        geradorDeIds,
        (CanalDeEventos) null,
        null);
  }

  private Encontros(
      RepositorioDeSalas repositorio,
      RepositorioDeEncontros encontrosRepo,
      TempoDasSalas tempo,
      LimitesSala limites,
      LimitesDoEncontro limitesDoEncontro,
      CatalogoDeCenarios catalogo,
      TransactionTemplate transacao,
      GeradorDeIds geradorDeIds,
      @Nullable CanalDeEventos canal,
      @Nullable ApplicationEventPublisher eventos) {
    this.repositorio = repositorio;
    this.encontrosRepo = encontrosRepo;
    this.tempo = tempo;
    this.limites = limites;
    this.limitesDoEncontro = limitesDoEncontro;
    this.catalogo = catalogo;
    this.transacao = transacao;
    PlatformTransactionManager gerenciador = transacao.getTransactionManager();
    if (gerenciador != null) {
      TransactionTemplate isolada = new TransactionTemplate(gerenciador);
      isolada.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
      this.transacaoIsolada = isolada;
    } else {
      this.transacaoIsolada = null;
    }
    this.geradorDeIds = geradorDeIds;
    this.canal = canal;
    this.eventos = eventos;
  }

  private record AvisoDeTempo(int restanteSegundos) {}

  private record EventoEncerrado(String encontroId, String motivo, boolean decisao) {}

  record Privada(String id, Convite convite) {}

  record EntradaPrivada(String id, ContaId criador, Cenario cenario) {}

  record Entrada(String token, Visao visao) {
    @Override
    public String toString() {
      return "Entrada[token=***]";
    }
  }

  private record Resposta<T>(@Nullable T valor, @Nullable ErroApi erro) {}

  private record ResultadoConsulta(Optional<Visao> visao, @Nullable Envio efemero) {}

  /** Exige transação do orquestrador, antes de ele travar fila/histórico. */
  void travarEstado() {
    repositorio.travarEstado();
  }

  Entrada criar(Apelido apelido, Cenario cenario) {
    return executar(agora -> {
      prepararCota(false, agora);
      String token = Segredos.novoToken(Segredos.BYTES_ASSENTO);
      Convite convite = Convite.novo();
      Participante a = Participante.anonimo(Assento.A, apelido, Segredos.resumo(token));
      Encontro sala =
          new Encontro(Segredos.novoIdDeSala(), a, convite, cenario, relogio(agora), limites);
      Visao visao = sala.consultar(Assento.A);
      repositorio.gravar(sala.registro());
      registrarCriacao(sala.id(), "ANONIMA", cenario.id());
      return new Entrada(token, visao);
    });
  }

  String criarPareada(ContaId a, Apelido apelidoA, ContaId b, Apelido apelidoB, Cenario cenario) {
    return criarPareada(a, apelidoA, Optional.empty(), b, apelidoB, Optional.empty(), cenario);
  }

  String criarPareada(
      ContaId a,
      Apelido apelidoA,
      Optional<FotoId> fotoA,
      ContaId b,
      Apelido apelidoB,
      Optional<FotoId> fotoB,
      Cenario cenario) {
    Objects.requireNonNull(fotoA);
    Objects.requireNonNull(fotoB);
    return executar(agora -> {
      prepararCota(true, agora);
      exigirSemEncontro(a, agora);
      exigirSemEncontro(b, agora);
      String id = geradorDeIds.novo().toString();
      Instant terminaEm = agora.plus(limitesDoEncontro.duracao());
      RetratoGravado retrato =
          new RetratoGravado(
              "AGUARDANDO_PRESENCA",
              Estado.inicial(),
              Map.of(
                  Assento.A,
                  new ParticipanteGravado(Assento.A, a, apelidoA.valor(), fotoA),
                  Assento.B,
                  new ParticipanteGravado(Assento.B, b, apelidoB.valor(), fotoB)),
              Optional.empty(),
              Set.of(),
              Optional.of(new AguardandoPresenca(agora, Set.of())),
              false);
      encontrosRepo.inserir(
          id,
          Origem.PUBLICO,
          cenario.id(),
          Optional.empty(),
          retrato,
          agora,
          Optional.of(terminaEm));
      registrarCriacao(id, "PAREADA", cenario.id());
      return id;
    });
  }

  Privada criarPrivada(ContaId conta, Apelido apelido, Cenario cenario) {
    return criarPrivada(conta, apelido, Optional.empty(), cenario);
  }

  Privada criarPrivada(
      ContaId conta, Apelido apelido, Optional<FotoId> fotoEleita, Cenario cenario) {
    return executar(agora -> {
      varrer(agora);
      return criarPrivadaProtegida(conta, apelido, fotoEleita, cenario, agora);
    });
  }

  void prepararPrivadosNaTransacao() {
    exigirTransacaoProtegida();
    varrer(tempo.agora());
  }

  Privada criarPrivadaNaTransacao(
      ContaId conta, Apelido apelido, Optional<FotoId> fotoEleita, Cenario cenario) {
    exigirTransacaoProtegida();
    return criarPrivadaProtegida(conta, apelido, fotoEleita, cenario, tempo.agora());
  }

  private Privada criarPrivadaProtegida(
      ContaId conta, Apelido apelido, Optional<FotoId> fotoEleita, Cenario cenario, Instant agora) {
    Objects.requireNonNull(fotoEleita);
    exigirSemEncontroProtegido(conta, agora);
    exigirCotaDeContas();
    String id = geradorDeIds.novo().toString();
    Convite convite = Convite.novo();
    RetratoGravado retrato =
        new RetratoGravado(
            "AGUARDANDO_CONVIDADO",
            Estado.inicial(),
            Map.of(
                Assento.A, new ParticipanteGravado(Assento.A, conta, apelido.valor(), fotoEleita)),
            Optional.empty(),
            Set.of(),
            Optional.of(new AguardandoConvidado(agora)),
            false);
    encontrosRepo.inserir(
        id,
        Origem.PRIVADO,
        cenario.id(),
        Optional.of(convite.resumo()),
        Optional.of(convite.valor()),
        retrato,
        agora,
        Optional.empty());
    registrarCriacao(id, "PRIVADA", cenario.id());
    return new Privada(id, convite);
  }

  Entrada entrar(@Nullable String convite, Apelido apelido) {
    return executar(agora -> {
      Registro registro =
          Optional.ofNullable(convite)
              .flatMap(valor -> repositorio.porConvite("ANONIMA", Segredos.resumo(valor)))
              .orElseThrow(() -> new ErroApi(Codigo.CONVITE_INVALIDO, "Este convite não vale."));
      String token = Segredos.novoToken(Segredos.BYTES_ASSENTO);
      Participante b = Participante.anonimo(Assento.B, apelido, Segredos.resumo(token));
      Visao visao = transformar(registro, agora, sala -> sala.entrar(b));
      return new Entrada(token, visao);
    });
  }

  EntradaPrivada entrarPrivado(String convite, ContaId convidado, Apelido apelido) {
    return entrarPrivado(convite, convidado, apelido, Optional.empty());
  }

  EntradaPrivada entrarPrivado(
      String convite, ContaId convidado, Apelido apelido, Optional<FotoId> fotoConvidado) {
    return executar(agora -> {
      varrer(agora);
      EncontroGravado gravado =
          encontrosRepo
              .porConvite(Segredos.resumo(convite))
              .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
      return aceitarPrivadoProtegido(gravado, convidado, apelido, fotoConvidado, agora);
    });
  }

  EntradaPrivada entrarPrivadoPorId(
      String id,
      ContaId criador,
      ContaId convidado,
      Apelido apelido,
      Optional<FotoId> fotoConvidado) {
    exigirTransacaoProtegida();
    EncontroGravado gravado =
        encontrosRepo
            .porId(id)
            .filter(g -> criadoPor(g, criador))
            .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
    if (criador.equals(convidado)) {
      throw CodigoSala.CONVITE_INVALIDO.erro();
    }
    return aceitarPrivadoProtegido(gravado, convidado, apelido, fotoConvidado, tempo.agora());
  }

  Optional<AberturaDeEncontro.ConvitePorId> convitePorId(String id, ContaId criador) {
    Instant agora = tempo.agora();
    return encontrosRepo
        .porId(id)
        .filter(g -> criadoPor(g, criador))
        .map(g -> new AberturaDeEncontro.ConvitePorId(g.cenarioId(), conviteDisponivel(g, agora)));
  }

  private static boolean criadoPor(EncontroGravado gravado, ContaId criador) {
    ParticipanteGravado a = gravado.retrato().participantes().get(Assento.A);
    return gravado.origem() == Origem.PRIVADO && a != null && a.conta().equals(criador);
  }

  private boolean conviteDisponivel(EncontroGravado gravado, Instant agora) {
    return gravado.origem() == Origem.PRIVADO
        && gravado.encerradoEm().isEmpty()
        && gravado.conviteResumo().isPresent()
        && ("AGUARDANDO_CONVIDADO".equals(gravado.retrato().faseDoEncontro())
            || "AGUARDANDO_CONVIDADO:A".equals(gravado.retrato().faseDoEncontro()))
        && gravado.retrato().faseNativa().map(AguardandoConvidado.class::isInstance).orElse(true)
        && !gravado.retrato().participantes().containsKey(Assento.B)
        && agora.isBefore(gravado.abertoEm().plus(limitesDoEncontro.conviteSemConvidado()));
  }

  private EntradaPrivada aceitarPrivadoProtegido(
      EncontroGravado gravado,
      ContaId convidado,
      Apelido apelido,
      Optional<FotoId> fotoConvidado,
      Instant agora) {
    Objects.requireNonNull(fotoConvidado);
    if (!conviteDisponivel(gravado, agora)) {
      throw CodigoSala.CONVITE_INVALIDO.erro();
    }
    exigirSemEncontroProtegido(convidado, agora);
    ParticipanteGravado pA =
        Optional.ofNullable(gravado.retrato().participantes().get(Assento.A))
            .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
    Map<Assento, Presenca> presencas = encontrosRepo.presencas(gravado.id());
    Map<Assento, ParticipanteGravado> participantes = new EnumMap<>(Assento.class);
    participantes.put(Assento.A, pA);
    participantes.put(
        Assento.B, new ParticipanteGravado(Assento.B, convidado, apelido.valor(), fotoConvidado));
    boolean aPresente = chegou(gravado, presencas, Assento.A);
    String fase = aPresente ? "AGUARDANDO_PRESENCA:A" : "AGUARDANDO_PRESENCA";
    Set<Assento> presentes = aPresente ? Set.of(Assento.A) : Set.of();
    RetratoGravado atualizado =
        new RetratoGravado(
            fase,
            gravado.retrato().jogo(),
            participantes,
            gravado.retrato().pedidoDeEncerrar(),
            gravado.retrato().consentimentoDeImagens(),
            Optional.of(new AguardandoPresenca(agora, presentes)),
            false);
    encontrosRepo.aceitarConvidado(
        gravado.id(),
        gravado.versao(),
        atualizado,
        convidado,
        agora.plus(limitesDoEncontro.duracao()));
    Cenario cenario = cenario(gravado.cenarioId());
    return new EntradaPrivada(gravado.id(), pA.conta(), cenario);
  }

  Optional<ContaId> criadorDoConvite(String convite) {
    Instant agora = tempo.agora();
    return encontrosRepo
        .porConvite(Segredos.resumo(convite))
        .filter(g -> g.encerradoEm().isEmpty() && g.origem() == Origem.PRIVADO)
        .filter(g -> !g.retrato().participantes().containsKey(Assento.B))
        .filter(g -> agora.isBefore(g.abertoEm().plus(limitesDoEncontro.conviteSemConvidado())))
        .map(g -> g.retrato().participantes().get(Assento.A))
        .filter(Objects::nonNull)
        .map(ParticipanteGravado::conta);
  }

  Entrada reivindicar(String salaId, ContaId conta) {
    return executar(agora -> {
      EncontroGravado gravado =
          encontrosRepo
              .porId(salaId)
              .filter(g -> g.encerradoEm().isEmpty())
              .orElseThrow(CodigoSala.ENCONTRO_INEXISTENTE::erro);
      Map<Assento, Presenca> presencas =
          presencasComSse(gravado, encontrosRepo.presencas(gravado.id()), agora);
      Encontro encontro = restaurarV80(gravado, presencas, agora, true);
      String token = Segredos.novoToken(Segredos.BYTES_ASSENTO);
      Encontro.Reivindicacao reivindicacao = encontro.reivindicar(conta, Segredos.resumo(token));
      encontrosRepo.registrarPresenca(gravado.id(), conta, agora);
      return new Entrada(token, reivindicacao.visao());
    });
  }

  Visao consultar(Optional<String> token) {
    return comAssento(token, (sala, assento) -> sala.consultar(assento));
  }

  Optional<Visao> consultar(ContaId conta) {
    ResultadoConsulta resultado =
        executar(agora ->
            localizarV80(conta, agora)
                .map(gravado -> {
                  Map<Assento, Presenca> presencasAntes = encontrosRepo.presencas(gravado.id());
                  Optional<ParticipanteGravado> proprio = participanteDaConta(gravado, conta);
                  boolean voltouDeAusencia =
                      proprio
                          .map(p -> {
                            Presenca antes = presencasAntes.get(p.assento());
                            return antes != null
                                && antes.chegouEm().isPresent()
                                && !contatoRecente(antes, agora);
                          })
                          .orElse(false);
                  encontrosRepo.registrarPresenca(gravado.id(), conta, agora);
                  Map<Assento, Presenca> presencasDepois =
                      presencasComSse(gravado, encontrosRepo.presencas(gravado.id()), agora);
                  Optional<Visao> visao =
                      restaurarV80(gravado, presencasDepois, agora, true)
                          .consultarSomenteLeitura(conta);
                  Envio efemero = null;
                  if (voltouDeAusencia
                      && canal != null
                      && gravado.retrato().participantes().size() == 2) {
                    ParticipanteGravado eu = proprio.orElseThrow();
                    ParticipanteGravado outro =
                        gravado.retrato().participantes().get(eu.assento().parceiro());
                    if (outro != null) {
                      Presenca presencaOutro = presencasDepois.get(outro.assento());
                      boolean outroConectado = contatoRecente(presencaOutro, agora);
                      presencaObservada.put(
                          gravado.id(),
                          Map.of(
                              Assento.A,
                              eu.assento() == Assento.A || outroConectado,
                              Assento.B,
                              eu.assento() == Assento.B || outroConectado));
                      if (presencaOutro != null
                          && presencaOutro.chegouEm().isPresent()
                          && outroConectado) {
                        efemero =
                            restaurarV80(gravado, presencasDepois, agora, false)
                                .consultarSomenteLeitura(outro.conta())
                                .map(visaoDoOutro ->
                                    new Envio(
                                        outro.conta(), new Evento("encontro.estado", visaoDoOutro)))
                                .orElse(null);
                      }
                    }
                  }
                  return new ResultadoConsulta(visao, efemero);
                })
                .orElseGet(() -> new ResultadoConsulta(Optional.empty(), null)));
    if (canal != null && resultado.efemero() != null) {
      canal.publicarEfemero(resultado.efemero().para(), resultado.efemero().evento());
    }
    return resultado.visao();
  }

  /**
   * Relê a visão vigente somente em modo leitura (ex.: resposta de conflito de versão após
   * rollback).
   */
  Optional<Visao> visaoAtual(ContaId conta) {
    Instant agora = tempo.agora();
    return encontrosRepo
        .ativoDe(conta)
        .flatMap(g -> {
          Map<Assento, Presenca> presencas =
              presencasComSse(g, encontrosRepo.presencas(g.id()), agora);
          if (g.encerradoEm().isPresent() || prazoVencido(g, presencas, agora) != null) {
            return Optional.empty();
          }
          return restaurarV80(g, presencas, agora, false).consultarSomenteLeitura(conta);
        });
  }

  Optional<ConsultaDeEncontros.EncontroResumo> resumoPorId(String id) {
    return encontrosRepo.porId(id).map(this::toResumo);
  }

  Optional<String> cenarioNome(String id) {
    return encontrosRepo.porId(id).map(g -> cenario(g.cenarioId()).nome());
  }

  private ConsultaDeEncontros.EncontroResumo toResumo(EncontroGravado gravado) {
    List<ContaId> participantes =
        gravado.retrato().participantes().values().stream()
            .map(ParticipanteGravado::conta)
            .toList();
    Map<Assento, Presenca> presencas = encontrosRepo.historicoPresencas(gravado.id());
    boolean ambosChegaram =
        presencas.size() == 2
            && presencas.values().stream().allMatch(p -> p.chegouEm().isPresent());
    boolean chegouEmAndamento =
        "EM_ANDAMENTO".equals(gravado.retrato().faseDoEncontro())
            || gravado.retrato().faseNativa().filter(EmAndamento.class::isInstance).isPresent()
            || ambosChegaram
            || gravado
                .motivo()
                .filter(m -> "TEMPO_ESGOTADO".equals(m) || "ACORDO".equals(m))
                .isPresent();
    return new ConsultaDeEncontros.EncontroResumo(
        gravado.id(),
        participantes,
        chegouEmAndamento,
        gravado.encerradoEm().orElse(null),
        gravado.motivo().orElse(null));
  }

  SituacaoDoEncontro situacaoParaChat(ContaId conta) {
    return situacaoParaChat(conta, false);
  }

  SituacaoDoEncontro situacaoParaChatCompartilhada(ContaId conta) {
    SituacaoDoEncontro previa = situacaoParaChat(conta, false);
    if (!(previa instanceof SituacaoDoEncontro.EmAndamento)) {
      return previa;
    }
    return situacaoParaChat(conta, true);
  }

  private SituacaoDoEncontro situacaoParaChat(ContaId conta, boolean travaCompartilhada) {
    Instant agora = tempo.agora();
    Optional<EncontroGravado> encontrado =
        travaCompartilhada
            ? encontrosRepo.ativoDeParaLeituraCompartilhada(conta)
            : encontrosRepo.ativoDe(conta);
    if (encontrado.isEmpty()) {
      return encontrosRepo.existeEncerradoRecente(conta, agora.minus(Duration.ofHours(24)))
          ? new SituacaoDoEncontro.SemChat()
          : new SituacaoDoEncontro.ForaDeEncontro();
    }
    EncontroGravado gravado = encontrado.get();
    Map<Assento, Presenca> presencas = encontrosRepo.presencas(gravado.id());
    Encerrado fim = prazoVencido(gravado, presencas, agora);
    if (fim != null) {
      if (travaCompartilhada && TransactionSynchronizationManager.isActualTransactionActive()) {
        // Evita abrir REQUIRES_NEW enquanto T1 ainda segura FOR SHARE na linha de encontro.
        TransactionSynchronizationManager.registerSynchronization(
            new TransactionSynchronization() {
              @Override
              public void afterCompletion(int status) {
                expirarIsolado(gravado, presencas, fim, agora);
              }
            });
      } else {
        expirarIsolado(gravado, presencas, fim, agora);
      }
      return new SituacaoDoEncontro.SemChat();
    }
    RetratoDoEncontro retrato =
        Encontro.retratoParaPrazo(gravado, presencas, limitesDoEncontro, agora);
    if (!(retrato.fase() instanceof EmAndamento)) {
      return new SituacaoDoEncontro.SemChat();
    }
    List<ContaId> participantes =
        gravado.retrato().participantes().values().stream()
            .map(ParticipanteGravado::conta)
            .toList();
    boolean imagensHabilitadas =
        gravado.retrato().consentimentoDeImagens().containsAll(Set.of(Assento.A, Assento.B));
    return new SituacaoDoEncontro.EmAndamento(
        UUID.fromString(gravado.id()), participantes, imagensHabilitadas);
  }

  Visao colocar(
      ContaId conta, @Nullable String pecaId, @Nullable String lugarId, @Nullable Long versao) {
    return comConta(
        conta,
        cenario -> {
          Peca peca = peca(cenario, pecaId);
          Optional<Lugar> destino = Optional.ofNullable(lugarId).map(id -> lugar(cenario, id));
          long atual = obrigatorio(versao);
          return (encontro, assento) -> encontro.colocar(assento, peca, destino, atual);
        });
  }

  Visao sinalizar(ContaId conta, @Nullable String pecaId, @Nullable String lugarId) {
    return comConta(
        conta,
        cenario -> {
          Peca peca = peca(cenario, pecaId);
          Lugar destino = lugar(cenario, lugarId);
          return (encontro, assento) -> encontro.sinalizar(assento, peca, destino);
        });
  }

  Visao confirmar(ContaId conta, @Nullable Boolean pronto, @Nullable Long versao) {
    return comConta(
        conta,
        cenario -> {
          long atual = obrigatorio(versao);
          boolean confirmado = obrigatorio(pronto);
          return (encontro, assento) -> encontro.confirmar(assento, confirmado, atual);
        });
  }

  Visao pedirAjuste(ContaId conta) {
    return comConta(conta, cenario -> Encontro::pedirAjuste);
  }

  Visao recusarAjuste(ContaId conta) {
    return comConta(conta, cenario -> Encontro::recusarAjuste);
  }

  Visao tocarAbertura(ContaId conta) {
    return comConta(conta, cenario -> Encontro::tocarAbertura);
  }

  Visao pedirEncerramento(ContaId conta) {
    return comConta(conta, cenario -> (encontro, assento) -> encontro.pedirEncerramento(assento));
  }

  Optional<Visao> responderEncerramento(ContaId conta, @Nullable Boolean aceito) {
    boolean aceitou = obrigatorio(aceito);
    return executar(agora -> {
      EncontroGravado gravado =
          localizarV80(conta, agora).orElseThrow(CodigoEncontro.FORA_DE_ENCONTRO::erro);
      encontrosRepo.registrarPresenca(gravado.id(), conta, agora);
      Map<Assento, Presenca> presencas =
          presencasComSse(gravado, encontrosRepo.presencas(gravado.id()), agora);
      Encontro encontro = restaurarV80(gravado, presencas, agora, true);
      Assento assento = encontro.entrarComConta(conta);
      return encontro.responderPedido(assento, aceitou);
    });
  }

  Visao consentirImagens(ContaId conta, @Nullable Boolean aceito) {
    boolean aceitou = obrigatorio(aceito);
    return comConta(
        conta, cenario -> (encontro, assento) -> encontro.consentirImagens(assento, aceitou));
  }

  void sair(ContaId conta) {
    executar(agora -> {
      localizarV80(conta, agora)
          .ifPresent(gravado -> {
            Map<Assento, Presenca> presencas = encontrosRepo.presencas(gravado.id());
            Encontro encontro = restaurarV80(gravado, presencas, agora, true);
            encontro.sair(conta);
          });
      return null;
    });
  }

  void encerrarPor(ContaId quem, bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivo) {
    executar(agora -> {
      localizarV80(quem, agora)
          .ifPresent(gravado -> {
            Map<Assento, Presenca> presencas = encontrosRepo.presencas(gravado.id());
            Encontro encontro = restaurarV80(gravado, presencas, agora, true);
            encontro.encerrarPor(quem, motivo);
          });
      return null;
    });
  }

  void encerrarAtivoDoPar(
      ContaId quem,
      ContaId outro,
      bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivo) {
    executar(agora -> {
      localizarV80(quem, agora)
          .filter(gravado ->
              gravado.retrato().participantes().values().stream()
                  .anyMatch(p -> p.conta().equals(outro)))
          .ifPresent(gravado -> {
            Map<Assento, Presenca> presencas = encontrosRepo.presencas(gravado.id());
            Encontro encontro = restaurarV80(gravado, presencas, agora, true);
            encontro.encerrarPor(quem, motivo);
          });
      return null;
    });
  }

  void verificarTempo(String encontroId) {
    executar(agora -> {
      encontrosRepo
          .porId(encontroId)
          .filter(g -> g.encerradoEm().isEmpty())
          .ifPresent(g -> {
            Map<Assento, Presenca> presencas =
                presencasComSse(g, encontrosRepo.presencas(g.id()), agora);
            restaurarV80(g, presencas, agora, true).verificarTempo();
          });
      return null;
    });
  }

  void verificarPresenca() {
    if (canal == null) {
      return;
    }
    Instant agora = tempo.agora();
    List<EncontroGravado> abertos = encontrosRepo.abertos();
    Set<String> idsAbertos = new HashSet<>();
    for (EncontroGravado aberto : abertos) {
      idsAbertos.add(aberto.id());
    }
    presencaObservada.keySet().retainAll(idsAbertos);
    if (abertos.isEmpty()) {
      return;
    }
    List<ContaId> todasContas = new ArrayList<>();
    for (EncontroGravado gravado : abertos) {
      Map<Assento, ParticipanteGravado> participantes = gravado.retrato().participantes();
      if (participantes.size() == 2) {
        ParticipanteGravado pA = participantes.get(Assento.A);
        ParticipanteGravado pB = participantes.get(Assento.B);
        if (pA != null && pB != null) {
          todasContas.add(pA.conta());
          todasContas.add(pB.conta());
        }
      }
    }
    Set<ContaId> conectadasSse = todasContas.isEmpty() ? Set.of() : canal.conectadas(todasContas);
    for (EncontroGravado gravado : abertos) {
      Map<Assento, ParticipanteGravado> participantes = gravado.retrato().participantes();
      ParticipanteGravado pA = participantes.get(Assento.A);
      ParticipanteGravado pB = participantes.get(Assento.B);
      if (participantes.size() != 2 || pA == null || pB == null) {
        continue;
      }
      Map<Assento, Presenca> presencas = encontrosRepo.presencas(gravado.id());
      Presenca presencaA = presencas.get(Assento.A);
      Presenca presencaB = presencas.get(Assento.B);
      if (presencaA == null
          || presencaA.chegouEm().isEmpty()
          || presencaB == null
          || presencaB.chegouEm().isEmpty()
          || prazoVencido(gravado, presencas, agora) != null) {
        continue;
      }
      boolean conectadoA = conectadasSse.contains(pA.conta()) || contatoRecente(presencaA, agora);
      boolean conectadoB = conectadasSse.contains(pB.conta()) || contatoRecente(presencaB, agora);
      Map<Assento, Boolean> anterior =
          presencaObservada.getOrDefault(gravado.id(), Map.of(Assento.A, true, Assento.B, true));
      boolean anteriorA = Boolean.TRUE.equals(anterior.get(Assento.A));
      boolean anteriorB = Boolean.TRUE.equals(anterior.get(Assento.B));
      presencaObservada.put(gravado.id(), Map.of(Assento.A, conectadoA, Assento.B, conectadoB));
      if ((conectadoB == anteriorB || !conectadoA) && (conectadoA == anteriorA || !conectadoB)) {
        continue;
      }
      Map<Assento, Presenca> comSse = presencasComSse(gravado, presencas, agora, conectadasSse);
      if (conectadoB != anteriorB && conectadoA) {
        restaurarV80(gravado, comSse, agora, false)
            .consultarSomenteLeitura(pA.conta())
            .ifPresent(visaoDeA ->
                canal.publicarEfemero(pA.conta(), new Evento("encontro.estado", visaoDeA)));
      }
      if (conectadoA != anteriorA && conectadoB) {
        restaurarV80(gravado, comSse, agora, false)
            .consultarSomenteLeitura(pB.conta())
            .ifPresent(visaoDeB ->
                canal.publicarEfemero(pB.conta(), new Evento("encontro.estado", visaoDeB)));
      }
    }
  }

  Visao colocar(
      Optional<String> token,
      @Nullable String pecaId,
      @Nullable String lugarId,
      @Nullable Long versao) {
    return comAssento(
        token,
        cenario -> {
          Peca peca = peca(cenario, pecaId);
          Optional<Lugar> destino = Optional.ofNullable(lugarId).map(id -> lugar(cenario, id));
          long atual = obrigatorio(versao);
          return (sala, assento) -> sala.colocar(assento, peca, destino, atual);
        });
  }

  Visao sinalizar(Optional<String> token, @Nullable String pecaId, @Nullable String lugarId) {
    return comAssento(
        token,
        cenario -> {
          Peca peca = peca(cenario, pecaId);
          Lugar destino = lugar(cenario, lugarId);
          return (sala, assento) -> sala.sinalizar(assento, peca, destino);
        });
  }

  Visao confirmar(Optional<String> token, @Nullable Boolean pronto, @Nullable Long versao) {
    return comAssento(
        token,
        cenario -> {
          long atual = obrigatorio(versao);
          boolean confirmado = obrigatorio(pronto);
          return (sala, assento) -> sala.confirmar(assento, confirmado, atual);
        });
  }

  Visao pedirAjuste(Optional<String> token) {
    return comAssento(token, Encontro::pedirAjuste);
  }

  Visao recusarAjuste(Optional<String> token) {
    return comAssento(token, Encontro::recusarAjuste);
  }

  Visao tocarAbertura(Optional<String> token) {
    return comAssento(token, Encontro::tocarAbertura);
  }

  void sair(Optional<String> token) {
    executar(agora -> {
      Registro registro = localizar(token);
      if (registro.encerradaEm() == null) {
        transformar(
            registro,
            agora,
            sala -> {
              sala.sair();
              return null;
            });
      } else if (!agora.isBefore(registro.encerradaEm().plus(limites.lapide()))) {
        throw inexistente();
      }
      return null;
    });
  }

  Optional<String> salaAtivaDe(ContaId conta) {
    return salaAtivaDe(conta, tempo.agora());
  }

  private Optional<String> salaAtivaDe(ContaId conta, Instant agora) {
    return encontrosRepo
        .ativoDe(conta)
        .filter(g ->
            g.encerradoEm().isEmpty()
                && prazoVencido(g, encontrosRepo.presencas(g.id()), agora) == null)
        .map(EncontroGravado::id);
  }

  boolean presente(String id, ContaId conta) {
    Instant agora = tempo.agora();
    return encontrosRepo
        .porId(id)
        .flatMap(g -> {
          Map<Assento, Presenca> presencas = encontrosRepo.presencas(g.id());
          if (g.encerradoEm().isPresent() || prazoVencido(g, presencas, agora) != null) {
            return Optional.empty();
          }
          return Optional.of(restaurarV80(g, presencas, agora, false).presente(conta));
        })
        .orElse(false);
  }

  boolean encontroAtivo(String id) {
    Instant agora = tempo.agora();
    Optional<EncontroGravado> gravado = encontrosRepo.porId(id);
    if (gravado.isPresent()) {
      EncontroGravado g = gravado.get();
      return g.encerradoEm().isEmpty()
          && prazoVencido(g, encontrosRepo.presencas(g.id()), agora) == null;
    }
    return repositorio
        .porId(id)
        .filter(r -> r.encerradaEm() == null && restaurar(r, agora).ativa())
        .isPresent();
  }

  Optional<AberturaDeEncontro.AcompanhamentoDoEncontro> acompanhar(
      String id, Collection<ContaId> contas) {
    Instant agora = tempo.agora();
    return encontrosRepo
        .porId(id)
        .map(g -> {
          Map<Assento, Presenca> presencas =
              g.encerradoEm().isPresent()
                  ? encontrosRepo.historicoPresencas(g.id())
                  : encontrosRepo.presencas(g.id());
          Set<ContaId> presentes = new HashSet<>();
          for (ContaId conta : contas) {
            if (presenteNoRegistro(g, presencas, conta)) {
              presentes.add(conta);
            }
          }
          if (g.encerradoEm().isPresent()) {
            boolean canceladoPorAusencia = g.motivo().map("CANCELADA"::equals).orElse(false);
            return new AberturaDeEncontro.AcompanhamentoDoEncontro(
                false, canceladoPorAusencia, Set.copyOf(presentes));
          }
          Encerrado fim = prazoVencido(g, presencas, agora);
          if (fim != null) {
            boolean canceladoPorAusencia =
                fim.motivo() == bipotheking.net.duora.encontro.dominio.MotivoEncerramento.CANCELADO;
            return new AberturaDeEncontro.AcompanhamentoDoEncontro(
                false, canceladoPorAusencia, Set.copyOf(presentes));
          }
          return new AberturaDeEncontro.AcompanhamentoDoEncontro(
              true, false, Set.copyOf(presentes));
        });
  }

  private static boolean presenteNoRegistro(
      EncontroGravado g, Map<Assento, Presenca> presencas, ContaId conta) {
    for (ParticipanteGravado p : g.retrato().participantes().values()) {
      if (conta.equals(p.conta())) {
        return chegou(g, presencas, p.assento());
      }
    }
    return false;
  }

  List<Instant> inicioDasVagas() {
    Instant agora = tempo.agora();
    return encontrosRepo.abertos().stream()
        .filter(g -> prazoVencido(g, encontrosRepo.presencas(g.id()), agora) == null)
        .flatMap(g ->
            switch (g.origem()) {
              case PUBLICO -> Optional.of(g.abertoEm()).stream();
              case PRIVADO -> g.terminaEm().map(t -> t.minus(limitesDoEncontro.duracao())).stream();
            })
        .toList();
  }

  void cancelarDaContaExcluida(ContaId conta) {
    executar(agora -> {
      for (EncontroGravado g : encontrosRepo.abertosDaConta(conta)) {
        Map<Assento, Presenca> presencas = encontrosRepo.presencas(g.id());
        Encontro encontro = restaurarV80(g, presencas, agora, true);
        encontro.encerrarPorExclusao(conta);
      }
      for (EncontroGravado encerrado : encontrosRepo.encerradosDaConta(conta)) {
        Optional<RetratoGravado> redigido = redigirParticipante(encerrado.retrato(), conta);
        if (redigido.isPresent()) {
          encontrosRepo.redigirEstado(encerrado.id(), encerrado.versao(), redigido.get());
        }
      }
      encontrosRepo.apagarParticipacaoDaConta(conta);
      for (Registro registro : repositorio.todas()) {
        if (registro.deContas() && registro.encerradaEm() == null) {
          Encontro sala = restaurar(registro, agora);
          if (sala.daConta(conta)) {
            sala.encerrar(MotivoEncerramento.CONTA_EXCLUIDA);
            repositorio.gravar(sala.registro());
          }
        }
      }
      return null;
    });
  }

  void cancelar(String id) {
    executar(agora -> {
      Optional<EncontroGravado> gravado =
          encontrosRepo.porId(id).filter(g -> g.encerradoEm().isEmpty());
      if (gravado.isPresent()) {
        EncontroGravado g = gravado.get();
        Map<Assento, Presenca> presencas = encontrosRepo.presencas(g.id());
        restaurarV80(g, presencas, agora, true).cancelar();
        return null;
      }
      repositorio
          .porId(id)
          .filter(r -> r.encerradaEm() == null)
          .ifPresent(r ->
              transformar(
                  r,
                  agora,
                  sala -> {
                    sala.cancelar();
                    return null;
                  }));
      return null;
    });
  }

  int total() {
    return repositorio.todas().size() + encontrosRepo.abertos().size();
  }

  int carregarNoBoot() {
    return executar(agora -> {
      varrerV80(agora);
      return encontrosRepo.abertos().size();
    });
  }

  void varrer() {
    executar(agora -> {
      varrer(agora);
      return null;
    });
  }

  private void varrer(Instant agora) {
    varrerV80(agora);
    for (Registro registro : repositorio.todas()) {
      Registro atual = registro;
      if (registro.encerradaEm() == null) {
        atual = restaurar(registro, agora).registro();
      }
      if (atual.encerradaEm() != null
          && !agora.isBefore(atual.encerradaEm().plus(limites.lapide()))) {
        repositorio.remover(atual.id());
      } else if (!atual.equals(registro)) {
        repositorio.gravar(atual);
      }
    }
  }

  private void varrerV80(Instant agora) {
    for (EncontroGravado gravado : encontrosRepo.abertos()) {
      Map<Assento, Presenca> presencas = encontrosRepo.presencas(gravado.id());
      Encerrado fim = prazoVencido(gravado, presencas, agora);
      if (fim != null) {
        try {
          restaurarV80(gravado, presencas, agora, true).expirar(fim);
        } catch (ConflitoDePersistencia conflito) {
          LOG.debug("Encontro {} já atualizado durante varredura", gravado.id(), conflito);
        }
      }
    }
  }

  private void prepararCota(boolean deContas, Instant agora) {
    varrer(agora);
    if (deContas) {
      exigirCotaDeContas();
      return;
    }
    List<Registro> tipo = repositorio.todas().stream().filter(r -> !r.deContas()).toList();
    if (tipo.size() >= limites.maximoTotal()) {
      tipo.stream()
          .filter(r -> r.encerradaEm() != null)
          .min(Comparator.comparing(Registro::encerradaEm))
          .ifPresent(r -> repositorio.remover(r.id()));
      tipo = repositorio.todas().stream().filter(r -> !r.deContas()).toList();
    }
    if (tipo.size() >= limites.maximoTotal()
        || tipo.stream().filter(r -> r.encerradaEm() == null).count() >= limites.maximoSalas()) {
      throw new ErroApi(Codigo.LIMITE_SALAS, "Há terraços demais abertos agora. Tente mais tarde.");
    }
  }

  private void exigirCotaDeContas() {
    if (encontrosRepo.abertos().size() >= limites.maximoTotal()) {
      throw new ErroApi(Codigo.LIMITE_SALAS, "Há terraços demais abertos agora. Tente mais tarde.");
    }
  }

  private void exigirSemEncontroProtegido(ContaId conta, Instant agora) {
    Optional<EncontroGravado> atual = encontrosRepo.ativoDe(conta);
    if (atual.isEmpty()) {
      return;
    }
    EncontroGravado gravado = atual.orElseThrow();
    Map<Assento, Presenca> presencas = encontrosRepo.presencas(gravado.id());
    Encerrado fim = prazoVencido(gravado, presencas, agora);
    if (fim == null) {
      throw CodigoSala.JA_EM_ENCONTRO.erro();
    }
    restaurarV80(gravado, presencas, agora, true).expirar(fim);
  }

  private static void exigirTransacaoProtegida() {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new org.springframework.transaction.IllegalTransactionStateException(
          "Efeito privado sem transação");
    }
  }

  private void exigirSemEncontro(ContaId conta, Instant agora) {
    if (localizarV80(conta, agora).isPresent()) {
      throw CodigoSala.JA_EM_ENCONTRO.erro();
    }
  }

  private Visao comAssento(Optional<String> token, BiFunction<Encontro, Assento, Visao> acao) {
    return comAssento(token, cenario -> acao);
  }

  private Visao comConta(
      ContaId conta, Function<Cenario, BiFunction<Encontro, Assento, Visao>> preparar) {
    return executar(agora -> {
      EncontroGravado gravado =
          localizarV80(conta, agora).orElseThrow(CodigoEncontro.FORA_DE_ENCONTRO::erro);
      Cenario cenario = cenario(gravado.cenarioId());
      BiFunction<Encontro, Assento, Visao> acao = preparar.apply(cenario);
      encontrosRepo.registrarPresenca(gravado.id(), conta, agora);
      Map<Assento, Presenca> presencas =
          presencasComSse(gravado, encontrosRepo.presencas(gravado.id()), agora);
      Encontro encontro = restaurarV80(gravado, presencas, agora, true);
      Assento assento = encontro.entrarComConta(conta);
      return acao.apply(encontro, assento);
    });
  }

  private Map<Assento, Presenca> presencasComSse(
      EncontroGravado gravado, Map<Assento, Presenca> presencas, Instant agora) {
    if (canal == null) {
      return presencas;
    }
    List<ContaId> contas =
        gravado.retrato().participantes().values().stream()
            .map(ParticipanteGravado::conta)
            .toList();
    if (contas.isEmpty()) {
      return presencas;
    }
    return presencasComSse(gravado, presencas, agora, canal.conectadas(contas));
  }

  private Map<Assento, Presenca> presencasComSse(
      EncontroGravado gravado,
      Map<Assento, Presenca> presencas,
      Instant agora,
      Set<ContaId> conectadasSse) {
    if (conectadasSse.isEmpty()) {
      return presencas;
    }
    Map<Assento, Presenca> resultado = new EnumMap<>(Assento.class);
    resultado.putAll(presencas);
    boolean alterou = false;
    for (ParticipanteGravado p : gravado.retrato().participantes().values()) {
      if (!conectadasSse.contains(p.conta())) {
        continue;
      }
      Presenca existente = presencas.get(p.assento());
      Optional<Instant> chegouEm = existente != null ? existente.chegouEm() : Optional.empty();
      Instant ultimo =
          existente != null && existente.ultimoContato().isPresent()
              ? (existente.ultimoContato().get().isAfter(agora)
                  ? existente.ultimoContato().get()
                  : agora)
              : agora;
      if (existente == null
          || existente.ultimoContato().isEmpty()
          || !existente.ultimoContato().get().equals(ultimo)) {
        resultado.put(p.assento(), new Presenca(p.assento(), chegouEm, Optional.of(ultimo)));
        alterou = true;
      }
    }
    return alterou ? Map.copyOf(resultado) : presencas;
  }

  private boolean contatoRecente(@Nullable Presenca presenca, Instant agora) {
    return presenca != null
        && presenca
            .ultimoContato()
            .map(contato -> agora.isBefore(contato.plus(limites.presenca())))
            .orElse(false);
  }

  private static Optional<ParticipanteGravado> participanteDaConta(
      EncontroGravado gravado, ContaId conta) {
    return gravado.retrato().participantes().values().stream()
        .filter(p -> conta.equals(p.conta()))
        .findFirst();
  }

  private Optional<EncontroGravado> localizarV80(ContaId conta, Instant agora) {
    Optional<EncontroGravado> encontrado = encontrosRepo.ativoDe(conta);
    if (encontrado.isEmpty()) {
      return Optional.empty();
    }
    EncontroGravado gravado = encontrado.get();
    Map<Assento, Presenca> presencas = encontrosRepo.presencas(gravado.id());
    Encerrado fim = prazoVencido(gravado, presencas, agora);
    if (fim != null) {
      expirarIsolado(gravado, presencas, fim, agora);
      return Optional.empty();
    }
    return encontrado;
  }

  /**
   * Grava e publica o encerramento vencido em transação própria ({@code REQUIRES_NEW}), sem
   * readquirir o lock global que a transação chamadora já segura, para que uma exceção de negócio
   * subsequente não desfaça o encerramento persistido nem o {@code AFTER_COMMIT}.
   */
  private void expirarIsolado(
      EncontroGravado gravado, Map<Assento, Presenca> presencas, Encerrado fim, Instant agora) {
    Runnable persistir =
        () -> {
          try {
            restaurarV80(gravado, presencas, agora, true).expirar(fim);
          } catch (ConflitoDePersistencia conflito) {
            LOG.debug("Encontro {} já atualizado durante expiração", gravado.id(), conflito);
          }
        };
    if (transacaoIsolada != null) {
      transacaoIsolada.executeWithoutResult(status -> persistir.run());
    } else {
      persistir.run();
    }
  }

  private @Nullable Encerrado prazoVencido(
      EncontroGravado g, Map<Assento, Presenca> presencas, Instant agora) {
    if (g.encerradoEm().isPresent()) {
      return null;
    }
    RetratoDoEncontro antes = Encontro.retratoParaPrazo(g, presencas, limitesDoEncontro, agora);
    RetratoDoEncontro depois =
        Encontro.vencerSePreciso(
            g.origem(), antes, agora, limitesDoEncontro, limites, g.terminaEm().orElse(null));
    return depois.fase() instanceof Encerrado fim ? fim : null;
  }

  private Encontro restaurarV80(
      EncontroGravado gravado,
      Map<Assento, Presenca> presencas,
      Instant agora,
      boolean comPersistencia) {
    Cenario cenario = cenario(gravado.cenarioId());
    Encontro.Persistidor persistidor =
        comPersistencia
            ? new Encontro.Persistidor() {
              @Override
              public void salvar(RetratoGravado novo) {
                encontrosRepo.salvar(gravado.id(), gravado.versao(), novo);
              }

              @Override
              public void encerrar(RetratoGravado novo, Instant em, String motivoSql) {
                encontrosRepo.encerrar(gravado.id(), gravado.versao(), novo, em, motivoSql);
              }

              @Override
              public void avisar(RetratoGravado retrato, int restanteSegundos) {
                publicarParaParticipantes(
                    retrato,
                    null,
                    p -> new Evento("encontro.aviso", new AvisoDeTempo(restanteSegundos)));
              }

              @Override
              public void publicarEstado(RetratoGravado retrato, Function<Assento, Visao> visaoDe) {
                publicarParaParticipantes(
                    retrato, null, p -> new Evento("encontro.estado", visaoDe.apply(p.assento())));
              }

              @Override
              public void publicarEncerramento(
                  RetratoGravado retrato,
                  bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivo,
                  Optional<ContaId> quem,
                  Instant em,
                  @Nullable ContaId contaExcluida,
                  boolean legadoExclusao) {
                ParticipanteGravado pA = retrato.participantes().get(Assento.A);
                ParticipanteGravado pB = retrato.participantes().get(Assento.B);
                boolean temPar = pA != null && pB != null;
                if (eventos != null && !legadoExclusao && temPar) {
                  eventos.publishEvent(
                      new EncontroEncerrado(
                          gravado.id(),
                          ParDeContas.de(pA.conta(), pB.conta()),
                          motivoEvento(motivo),
                          quem,
                          em,
                          gravado.cenarioId()));
                }
                publicarParaParticipantes(
                    retrato,
                    contaExcluida,
                    p -> {
                      if (legadoExclusao) {
                        return new Evento(
                            "encontro.encerrado",
                            new EventoEncerrado(gravado.id(), "TERMINOU", false));
                      }
                      boolean ehQuem = quem.map(q -> q.equals(p.conta())).orElse(false);
                      String motivoTexto = ehQuem ? motivo.name() : motivo.paraQuemFicou();
                      boolean decisao =
                          temPar
                              && switch (motivo) {
                                case TEMPO_ESGOTADO, ACORDO, SAIU -> true;
                                case DENUNCIA, BLOQUEIO -> !ehQuem;
                                case CANCELADO, CONVITE_EXPIROU, SUSPENSAO, BANIMENTO -> false;
                              };
                      return new Evento(
                          "encontro.encerrado",
                          new EventoEncerrado(gravado.id(), motivoTexto, decisao));
                    });
              }
            }
            : null;
    return Encontro.gravado(
        gravado,
        cenario,
        relogio(agora),
        limites,
        limitesDoEncontro,
        gravado.conviteValor().map(Convite::new),
        presencas,
        persistidor);
  }

  private void publicarParaParticipantes(
      RetratoGravado retrato,
      @Nullable ContaId contaExcluida,
      Function<ParticipanteGravado, Evento> criador) {
    if (canal == null || !TransactionSynchronizationManager.isActualTransactionActive()) {
      return;
    }
    List<Envio> envios = new ArrayList<>(2);
    for (ParticipanteGravado p : retrato.participantes().values()) {
      if (!p.conta().equals(contaExcluida)) {
        envios.add(new Envio(p.conta(), criador.apply(p)));
      }
    }
    canal.publicar(envios);
  }

  private Cenario cenario(String cenarioId) {
    return catalogo
        .porId(cenarioId)
        .orElseThrow(() -> new IllegalStateException("Estado persistido de sala inválido"));
  }

  private static boolean chegou(
      EncontroGravado gravado, Map<Assento, Presenca> presencas, Assento assento) {
    if (Optional.ofNullable(presencas.get(assento)).flatMap(Presenca::chegouEm).isPresent()) {
      return true;
    }
    String fase = gravado.retrato().faseDoEncontro();
    if ("EM_ANDAMENTO".equals(fase)) {
      return true;
    }
    return switch (assento) {
      case A -> "AGUARDANDO_CONVIDADO:A".equals(fase) || "AGUARDANDO_PRESENCA:A".equals(fase);
      case B -> "AGUARDANDO_PRESENCA:B".equals(fase) || "EM_ANDAMENTO:B".equals(fase);
    };
  }

  private static Optional<RetratoGravado> redigirParticipante(
      RetratoGravado retrato, ContaId conta) {
    boolean mudou = false;
    Map<Assento, ParticipanteGravado> participantes = new EnumMap<>(Assento.class);
    for (var entry : retrato.participantes().entrySet()) {
      ParticipanteGravado p = entry.getValue();
      if (conta.equals(p.conta())
          && (!"Conta excluída".equals(p.apelido()) || p.fotoEleita().isPresent())) {
        participantes.put(
            entry.getKey(),
            new ParticipanteGravado(p.assento(), p.conta(), "Conta excluída", Optional.empty()));
        mudou = true;
      } else {
        participantes.put(entry.getKey(), p);
      }
    }
    if (!mudou) {
      return Optional.empty();
    }
    return Optional.of(
        new RetratoGravado(
            retrato.faseDoEncontro(),
            retrato.jogo(),
            participantes,
            retrato.pedidoDeEncerrar(),
            retrato.consentimentoDeImagens(),
            retrato.faseNativa(),
            retrato.avisoFinalEnviado()));
  }

  private Visao comAssento(
      Optional<String> token, Function<Cenario, BiFunction<Encontro, Assento, Visao>> preparar) {
    return executar(agora -> {
      Registro registro = localizar(token);
      Cenario cenario =
          catalogo
              .porId(registro.cenario())
              .orElseThrow(() -> new IllegalStateException("Estado persistido de sala inválido"));
      BiFunction<Encontro, Assento, Visao> acao = preparar.apply(cenario);
      exigirAberta(registro, agora);
      String resumo = Segredos.resumo(token.orElseThrow());
      Assento assento =
          registro.assentosEmitidos().entrySet().stream()
              .filter(e -> e.getValue().equals(resumo))
              .map(e -> e.getKey())
              .findFirst()
              .orElseThrow(Encontros::inexistente);
      return transformar(registro, agora, sala -> acao.apply(sala, assento));
    });
  }

  private Registro localizar(Optional<String> token) {
    String resumo =
        Segredos.resumo(
            token.orElseThrow(
                () -> new ErroApi(Codigo.SEM_ASSENTO, "Entre num terraço para continuar.")));
    return repositorio
        .porToken(resumo)
        .filter(registro -> !registro.deContas())
        .orElseThrow(Encontros::inexistente);
  }

  private void exigirAberta(Registro registro, Instant agora) {
    if (registro.encerradaEm() != null) {
      if (!agora.isBefore(registro.encerradaEm().plus(limites.lapide()))) {
        throw inexistente();
      }
      throw ErroApi.encerrada(MotivoEncerramento.valueOf(registro.motivo()));
    }
  }

  private <T> T transformar(Registro registro, Instant agora, Function<Encontro, T> acao) {
    exigirAberta(registro, agora);
    Encontro sala = restaurar(registro, agora);
    try {
      T valor = acao.apply(sala);
      repositorio.gravar(sala.registro());
      return valor;
    } catch (ErroApi recusa) {
      repositorio.gravar(sala.registro());
      throw recusa;
    }
  }

  private Encontro restaurar(Registro registro, Instant agora) {
    Cenario cenario =
        catalogo
            .porId(registro.cenario())
            .orElseThrow(() -> new IllegalStateException("Estado persistido de sala inválido"));
    return new Encontro(registro, cenario, relogio(agora), limites);
  }

  private <T> T executar(Function<Instant, T> acao) {
    Resposta<T> resposta =
        Objects.requireNonNull(
            transacao.execute(status -> {
              repositorio.travarEstado();
              Instant agora = tempo.agora();
              try {
                return new Resposta<>(acao.apply(agora), null);
              } catch (ErroApi recusa) {
                return new Resposta<T>(null, recusa);
              }
            }));
    if (resposta.erro() != null) {
      throw resposta.erro();
    }
    return resposta.valor();
  }

  private static Clock relogio(Instant agora) {
    return Clock.fixed(agora, ZoneOffset.UTC);
  }

  private void registrarCriacao(String id, String tipo, String cenarioId) {
    if (eventos != null) {
      eventos.publishEvent(new EncontroCriado(id, tipo, cenarioId));
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            LOG.info("Encontro {} criada (tipo={}, cenario={})", id, tipo, cenarioId);
          }
        });
  }

  private static ErroApi inexistente() {
    return new ErroApi(Codigo.SALA_INEXISTENTE, "Este terraço não existe mais.");
  }

  private static Peca peca(Cenario cenario, @Nullable String id) {
    return Optional.ofNullable(id)
        .flatMap(cenario::peca)
        .orElseThrow(() -> new ErroApi(Codigo.PECA_INVALIDA, "Peça desconhecida."));
  }

  private static Lugar lugar(Cenario cenario, @Nullable String id) {
    return Optional.ofNullable(id)
        .flatMap(cenario::lugar)
        .orElseThrow(() -> new ErroApi(Codigo.LUGAR_INVALIDO, "Lugar desconhecido."));
  }

  private static EncontroEncerrado.Motivo motivoEvento(
      bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivo) {
    return switch (motivo) {
      case TEMPO_ESGOTADO -> EncontroEncerrado.Motivo.TEMPO_ESGOTADO;
      case ACORDO -> EncontroEncerrado.Motivo.ACORDO;
      case SAIU -> EncontroEncerrado.Motivo.SAIU;
      case DENUNCIA -> EncontroEncerrado.Motivo.DENUNCIA;
      case BLOQUEIO -> EncontroEncerrado.Motivo.BLOQUEIO;
      case SUSPENSAO -> EncontroEncerrado.Motivo.SUSPENSAO;
      case BANIMENTO -> EncontroEncerrado.Motivo.BANIMENTO;
      case CONVITE_EXPIROU -> EncontroEncerrado.Motivo.CONVITE_EXPIROU;
      case CANCELADO -> EncontroEncerrado.Motivo.CANCELADO;
    };
  }

  private static <T> T obrigatorio(@Nullable T valor) {
    if (valor == null) {
      throw new ErroDeNegocio(CodigoWeb.CORPO_INVALIDO, "Falta um campo obrigatório.");
    }
    return valor;
  }
}
