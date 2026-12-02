package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.RepositorioDeEncontros.Origem;
import bipotheking.net.duora.encontro.RepositorioDeSalas.Registro;
import bipotheking.net.duora.encontro.RetratoGravado.ParticipanteGravado;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Lugar;
import bipotheking.net.duora.game.Peca;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.sala.CodigoSala;
import bipotheking.net.duora.web.CodigoWeb;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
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
  private final GeradorDeIds geradorDeIds;
  private final @Nullable JdbcClient jdbc;
  private final Map<String, String> convitesAbertos = new ConcurrentHashMap<>();
  private final Map<String, Set<Assento>> chegadasLocais = new ConcurrentHashMap<>();
  private final Map<String, Map<Assento, Instant>> contatosLocais = new ConcurrentHashMap<>();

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
      @Autowired(required = false) @Nullable JdbcClient jdbc) {
    this.repositorio = repositorio;
    this.encontrosRepo = encontrosRepo;
    this.tempo = tempo;
    this.limites = limites;
    this.limitesDoEncontro = limitesDoEncontro;
    this.catalogo = catalogo;
    this.transacao = transacao;
    this.geradorDeIds = geradorDeIds;
    this.jdbc = jdbc;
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
        null);
  }

  record Privada(String id, Convite convite) {}

  record EntradaPrivada(String id, ContaId criador, Cenario cenario) {}

  record Entrada(String token, Visao visao) {
    @Override
    public String toString() {
      return "Entrada[token=***]";
    }
  }

  private record Resposta<T>(@Nullable T valor, @Nullable ErroApi erro) {}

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
      registrarCriacao(sala.id(), "ANONIMA");
      return new Entrada(token, visao);
    });
  }

  String criarPareada(ContaId a, Apelido apelidoA, ContaId b, Apelido apelidoB, Cenario cenario) {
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
                  new ParticipanteGravado(Assento.A, a, apelidoA.valor(), Optional.empty()),
                  Assento.B,
                  new ParticipanteGravado(Assento.B, b, apelidoB.valor(), Optional.empty())),
              Optional.empty(),
              Set.of());
      encontrosRepo.inserir(
          id,
          Origem.PUBLICO,
          cenario.id(),
          Optional.empty(),
          retrato,
          agora,
          Optional.of(terminaEm));
      registrarCriacao(id, "PAREADA");
      return id;
    });
  }

  Privada criarPrivada(ContaId conta, Apelido apelido, Cenario cenario) {
    return executar(agora -> {
      varrer(agora);
      exigirSemEncontro(conta, agora);
      prepararCota(true, agora);
      String id = geradorDeIds.novo().toString();
      Convite convite = Convite.novo();
      RetratoGravado retrato =
          new RetratoGravado(
              "AGUARDANDO_CONVIDADO",
              Estado.inicial(),
              Map.of(
                  Assento.A,
                  new ParticipanteGravado(Assento.A, conta, apelido.valor(), Optional.empty())),
              Optional.empty(),
              Set.of());
      encontrosRepo.inserir(
          id,
          Origem.PRIVADO,
          cenario.id(),
          Optional.of(convite.resumo()),
          retrato,
          agora,
          Optional.empty());
      convitesAbertos.put(id, convite.valor());
      registrarRollback(() -> {
        convitesAbertos.remove(id);
        chegadasLocais.remove(id);
        contatosLocais.remove(id);
      });
      registrarCriacao(id, "PRIVADA");
      return new Privada(id, convite);
    });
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
    return executar(agora -> {
      varrer(agora);
      EncontroGravado gravado =
          encontrosRepo
              .porConvite(Segredos.resumo(convite))
              .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
      if (gravado.origem() != Origem.PRIVADO
          || gravado.retrato().participantes().containsKey(Assento.B)
          || !agora.isBefore(gravado.abertoEm().plus(limitesDoEncontro.conviteSemConvidado()))) {
        throw CodigoSala.CONVITE_INVALIDO.erro();
      }
      exigirSemEncontro(convidado, agora);
      ParticipanteGravado pA =
          Optional.ofNullable(gravado.retrato().participantes().get(Assento.A))
              .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
      Map<Assento, ParticipanteGravado> participantes = new EnumMap<>(Assento.class);
      participantes.put(Assento.A, pA);
      participantes.put(
          Assento.B,
          new ParticipanteGravado(Assento.B, convidado, apelido.valor(), Optional.empty()));
      String fase =
          "AGUARDANDO_CONVIDADO:A".equals(gravado.retrato().faseDoEncontro())
                  || chegouLocal(gravado.id(), Assento.A)
              ? "AGUARDANDO_PRESENCA:A"
              : "AGUARDANDO_PRESENCA";
      RetratoGravado atualizado =
          new RetratoGravado(
              fase,
              gravado.retrato().jogo(),
              participantes,
              gravado.retrato().pedidoDeEncerrar(),
              gravado.retrato().consentimentoDeImagens());
      encontrosRepo.aceitarConvidado(
          gravado.id(),
          gravado.versao(),
          atualizado,
          convidado,
          agora.plus(limitesDoEncontro.duracao()));
      registrarCommit(() -> convitesAbertos.remove(gravado.id()));
      Cenario cenario = cenario(gravado.cenarioId());
      return new EntradaPrivada(gravado.id(), pA.conta(), cenario);
    });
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
      Encontro encontro = restaurarV80(gravado, agora, true);
      String token = Segredos.novoToken(Segredos.BYTES_ASSENTO);
      Encontro.Reivindicacao reivindicacao = encontro.reivindicar(conta, Segredos.resumo(token));
      assentoDaConta(gravado, conta)
          .ifPresent(assento -> registrarPresencaLocalAposCommit(gravado.id(), assento, agora));
      return new Entrada(token, reivindicacao.visao());
    });
  }

  Visao consultar(Optional<String> token) {
    return comAssento(token, (sala, assento) -> sala.consultar(assento));
  }

  Optional<Visao> consultar(ContaId conta) {
    return executar(agora ->
        localizarV80(conta, agora)
            .flatMap(gravado -> {
              Encontro encontro = restaurarV80(gravado, agora, true);
              Optional<Visao> visao = encontro.consultarSomenteLeitura(conta);
              visao.ifPresent(v -> registrarPresencaLocal(gravado.id(), v.voce().assento(), agora));
              return visao;
            }));
  }

  /**
   * Relê a visão vigente somente em modo leitura (ex.: resposta de conflito de versão após
   * rollback).
   */
  Optional<Visao> visaoAtual(ContaId conta) {
    Instant agora = tempo.agora();
    return encontrosRepo
        .ativoDe(conta)
        .filter(g -> g.encerradoEm().isEmpty() && prazoVencido(g, agora) == null)
        .flatMap(g -> restaurarV80(g, agora, false).consultarSomenteLeitura(conta));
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

  void sair(ContaId conta) {
    executar(agora -> {
      localizarV80(conta, agora)
          .ifPresent(gravado -> {
            Encontro encontro = restaurarV80(gravado, agora, true);
            encontro.sair();
            limparMemoriaAposCommit(gravado.id());
          });
      return null;
    });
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
        .filter(g -> g.encerradoEm().isEmpty() && prazoVencido(g, agora) == null)
        .map(EncontroGravado::id);
  }

  boolean presente(String id, ContaId conta) {
    Instant agora = tempo.agora();
    return encontrosRepo
        .porId(id)
        .filter(g -> g.encerradoEm().isEmpty() && prazoVencido(g, agora) == null)
        .map(g -> restaurarV80(g, agora, false).presente(conta))
        .orElse(false);
  }

  boolean encontroAtivo(String id) {
    Instant agora = tempo.agora();
    Optional<EncontroGravado> gravado = encontrosRepo.porId(id);
    if (gravado.isPresent()) {
      return gravado
          .filter(g -> g.encerradoEm().isEmpty() && prazoVencido(g, agora) == null)
          .isPresent();
    }
    return repositorio
        .porId(id)
        .filter(r -> r.encerradaEm() == null && restaurar(r, agora).ativa())
        .isPresent();
  }

  List<Instant> inicioDasVagas() {
    Instant agora = tempo.agora();
    return encontrosRepo.abertos().stream()
        .filter(g -> prazoVencido(g, agora) == null)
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
        Encontro encontro = restaurarV80(g, agora, true);
        encontro.encerrarPorExclusao(conta);
        limparMemoriaAposCommit(g.id());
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
        Encontro encontro = restaurarV80(gravado.get(), agora, true);
        encontro.cancelar();
        limparMemoriaAposCommit(id);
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
      Encerramento fim = prazoVencido(gravado, agora);
      if (fim != null) {
        try {
          restaurarV80(gravado, fim.em(), true).encerrar(fim.motivo());
          limparMemoriaAposCommit(gravado.id());
        } catch (ConflitoDePersistencia conflito) {
          LOG.debug("Encontro {} já atualizado durante varredura", gravado.id(), conflito);
        }
      }
    }
  }

  private void prepararCota(boolean deContas, Instant agora) {
    varrer(agora);
    if (deContas) {
      if (encontrosRepo.abertos().size() >= limites.maximoTotal()) {
        throw new ErroApi(
            Codigo.LIMITE_SALAS, "Há terraços demais abertos agora. Tente mais tarde.");
      }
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
      Encontro encontro = restaurarV80(gravado, agora, true);
      Assento assento = encontro.entrarComConta(conta);
      Visao visao = acao.apply(encontro, assento);
      registrarPresencaLocalAposCommit(gravado.id(), assento, agora);
      return visao;
    });
  }

  private Optional<EncontroGravado> localizarV80(ContaId conta, Instant agora) {
    Optional<EncontroGravado> encontrado = encontrosRepo.ativoDe(conta);
    if (encontrado.isEmpty()) {
      return Optional.empty();
    }
    EncontroGravado gravado = encontrado.get();
    Encerramento fim = prazoVencido(gravado, agora);
    if (fim != null) {
      restaurarV80(gravado, fim.em(), true).encerrar(fim.motivo());
      limparMemoriaAposCommit(gravado.id());
      return Optional.empty();
    }
    return encontrado;
  }

  private @Nullable Encerramento prazoVencido(EncontroGravado g, Instant agora) {
    if (g.encerradoEm().isPresent()) {
      return null;
    }
    if (g.origem() == Origem.PRIVADO && !g.retrato().participantes().containsKey(Assento.B)) {
      Instant expiraConvite = g.abertoEm().plus(limitesDoEncontro.conviteSemConvidado());
      return agora.isBefore(expiraConvite)
          ? null
          : new Encerramento(MotivoEncerramento.CONVITE_EXPIROU, expiraConvite);
    }
    if (g.origem() == Origem.PRIVADO
        && g.terminaEm().isPresent()
        && !chegouPersistidoOuLocal(g, Assento.B)) {
      Instant reserva = g.terminaEm().get().minus(limitesDoEncontro.duracao());
      Instant limiteEntrada = reserva.plus(limites.prazoParaEntrar());
      if (agora.isAfter(limiteEntrada)) {
        return new Encerramento(MotivoEncerramento.CANCELADA, limiteEntrada);
      }
    }
    if (g.terminaEm().isPresent() && !agora.isBefore(g.terminaEm().get())) {
      return new Encerramento(MotivoEncerramento.TEMPO_ESGOTADO, g.terminaEm().get());
    }
    return null;
  }

  private Encontro restaurarV80(EncontroGravado gravado, Instant agora, boolean comPersistencia) {
    Cenario cenario = cenario(gravado.cenarioId());
    Set<Assento> locais = chegadasLocais.getOrDefault(gravado.id(), Set.of());
    Map<Assento, Instant> contatos = contatosLocais.getOrDefault(gravado.id(), Map.of());
    Encontro.Persistidor persistidor =
        comPersistencia
            ? new Encontro.Persistidor() {
              @Override
              public void salvar(RetratoGravado novo) {
                encontrosRepo.salvar(gravado.id(), gravado.versao(), novo);
              }

              @Override
              public void encerrar(RetratoGravado novo, Encerramento fim) {
                encontrosRepo.encerrar(
                    gravado.id(), gravado.versao(), novo, fim.em(), fim.motivo().name());
              }
            }
            : null;
    return Encontro.gravado(
        gravado,
        cenario,
        relogio(agora),
        limites,
        limitesDoEncontro,
        conviteAberto(gravado),
        locais,
        contatos,
        persistidor);
  }

  private Optional<Convite> conviteAberto(EncontroGravado gravado) {
    if (gravado.conviteResumo().isEmpty()) {
      return Optional.empty();
    }
    String emMemoria = convitesAbertos.get(gravado.id());
    if (emMemoria != null) {
      return Optional.of(new Convite(emMemoria));
    }
    ParticipanteGravado pA = gravado.retrato().participantes().get(Assento.A);
    if (jdbc == null || pA == null) {
      return Optional.empty();
    }
    return jdbc.sql(
            """
            select resposta->>'convite'
            from chave_de_idempotencia
            where escopo = :escopo and resposta->>'encontroId' = :encontroId
            order by criada_em desc
            limit 1
            """)
        .param("escopo", "convite-criar:" + pA.conta().valor())
        .param("encontroId", gravado.id())
        .query(String.class)
        .optional()
        .filter(valor -> !valor.isBlank())
        .map(Convite::new);
  }

  private Cenario cenario(String cenarioId) {
    return catalogo
        .porId(cenarioId)
        .orElseThrow(() -> new IllegalStateException("Estado persistido de sala inválido"));
  }

  private Optional<Assento> assentoDaConta(EncontroGravado gravado, ContaId conta) {
    return gravado.retrato().participantes().values().stream()
        .filter(p -> conta.equals(p.conta()))
        .map(ParticipanteGravado::assento)
        .findFirst();
  }

  private boolean chegouPersistidoOuLocal(EncontroGravado gravado, Assento assento) {
    if (chegouLocal(gravado.id(), assento)) {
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

  private boolean chegouLocal(String id, Assento assento) {
    return chegadasLocais.getOrDefault(id, Set.of()).contains(assento);
  }

  private void registrarPresencaLocal(String id, Assento assento, Instant agora) {
    chegadasLocais.computeIfAbsent(id, _ -> ConcurrentHashMap.newKeySet()).add(assento);
    contatosLocais.computeIfAbsent(id, _ -> new ConcurrentHashMap<>()).put(assento, agora);
  }

  private void registrarPresencaLocalAposCommit(String id, Assento assento, Instant agora) {
    registrarCommit(() -> registrarPresencaLocal(id, assento, agora));
  }

  private void limparMemoriaAposCommit(String id) {
    registrarCommit(() -> {
      convitesAbertos.remove(id);
      chegadasLocais.remove(id);
      contatosLocais.remove(id);
    });
  }

  private static void registrarCommit(Runnable acao) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              acao.run();
            }
          });
    } else {
      acao.run();
    }
  }

  private static void registrarRollback(Runnable acao) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
              if (status != STATUS_COMMITTED) {
                acao.run();
              }
            }
          });
    }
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

  private static void registrarCriacao(String id, String tipo) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            LOG.info("Encontro {} criada ({})", id, tipo);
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

  private static <T> T obrigatorio(@Nullable T valor) {
    if (valor == null) {
      throw new ErroDeNegocio(CodigoWeb.CORPO_INVALIDO, "Falta um campo obrigatório.");
    }
    return valor;
  }
}
