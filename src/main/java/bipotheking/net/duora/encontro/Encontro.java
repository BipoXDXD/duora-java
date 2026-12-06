package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.dominio.DecisaoDoEncontro;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoConvidado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoPresenca;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.EmAndamento;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.Encerrado;
import bipotheking.net.duora.encontro.dominio.PedidoDeEncerrar;
import bipotheking.net.duora.encontro.dominio.RegrasDoEncontro;
import bipotheking.net.duora.encontro.dominio.RetratoDoEncontro;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.game.Decisao;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Fase;
import bipotheking.net.duora.game.Lugar;
import bipotheking.net.duora.game.Peca;
import bipotheking.net.duora.game.Recusa;
import bipotheking.net.duora.game.Regras;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.perfil.UrlDaFoto;
import bipotheking.net.duora.sala.CodigoSala;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Uma sala com duas pessoas. Toda mudança acontece sob o lock da sala e publica um {@link Retrato}
 * novo; leituras usam o retrato publicado.
 */
final class Encontro {

  private static final Logger LOG = LoggerFactory.getLogger(Encontro.class);

  /** Retorno write-through para encontros persistidos na tabela V80. */
  interface Persistidor {
    void salvar(RetratoGravado novo);

    void encerrar(RetratoGravado novo, Instant em, String motivoSql);

    void avisar(RetratoGravado retrato, int restanteSegundos);

    void publicarEstado(RetratoGravado retrato, Function<Assento, Visao> visaoDe);

    void publicarEncerramento(
        RetratoGravado retrato,
        bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivo,
        Optional<ContaId> quem,
        Instant em,
        @Nullable ContaId contaExcluida,
        boolean legadoExclusao);
  }

  private final String id;
  private final String resumoConvite;
  private final Cenario cenario;
  private final Clock relogio;
  private final LimitesSala limites;
  private final LimitesDoEncontro limitesDoEncontro;
  private final Instant abertaEm;
  private final Tipo tipo;
  private final @Nullable Instant terminaEm;
  private final @Nullable Persistidor persistidor;
  private final Map<ContaId, Optional<FotoId>> fotosEleitas;
  private final Set<Assento> consentimentoDeImagens;
  private FaseDoEncontro faseNativa;
  private boolean avisoFinalEnviado;
  private @Nullable String ultimaFasePersistida;
  private @Nullable Estado ultimoEstadoPersistido;
  private @Nullable FaseDoEncontro ultimaFaseNativaPersistida;
  private Set<Assento> ultimoConsentimentoPersistido = Set.of();
  private boolean ultimoAvisoPersistido;
  private @Nullable ContaId contaRedigida;

  /**
   * B de uma sala ligada a contas: fixo na pareada, definido na entrada do convidado na privada.
   */
  private volatile @Nullable Participante reservado;

  /** Desde quando a sala ocupa vaga de encontro; vazio no anônimo e na privada sem convidado. */
  private volatile @Nullable Instant ocupaVagaDesde;

  private final Set<Assento> reivindicados = EnumSet.noneOf(Assento.class);
  private final ReentrantLock trava = new ReentrantLock();
  private volatile Retrato retrato;

  /** De onde a sala veio: do terraço anônimo, da fila ou de um convite privado entre contas. */
  private enum Tipo {
    ANONIMA,
    PAREADA,
    PRIVADA
  }

  /** Encontro do terraço anônimo: A sentado, à espera de quem usar o convite. */
  Encontro(
      String id,
      Participante criador,
      Convite convite,
      Cenario cenario,
      Clock relogio,
      LimitesSala limites) {
    this(
        id,
        convite.resumo(),
        cenario,
        relogio,
        limites,
        Tipo.ANONIMA,
        null,
        abertaEm -> Retrato.aberto(criador, convite, abertaEm));
  }

  private Encontro(
      String id,
      String resumoConvite,
      Cenario cenario,
      Clock relogio,
      LimitesSala limites,
      Tipo tipo,
      @Nullable Participante reservado,
      Function<Instant, Retrato> retratoInicial) {
    this.id = id;
    this.resumoConvite = resumoConvite;
    this.cenario = cenario;
    this.relogio = relogio;
    this.limites = limites;
    this.limitesDoEncontro = LimitesDoEncontro.PADRAO;
    this.abertaEm = relogio.instant();
    this.tipo = tipo;
    this.terminaEm = null;
    this.persistidor = null;
    this.fotosEleitas = Map.of();
    this.consentimentoDeImagens = Set.of();
    this.faseNativa =
        tipo == Tipo.PAREADA || reservado != null
            ? new AguardandoPresenca(this.abertaEm, Set.of())
            : new AguardandoConvidado(this.abertaEm);
    this.avisoFinalEnviado = false;
    this.reservado = reservado;
    this.ocupaVagaDesde = tipo == Tipo.PAREADA ? abertaEm : null;
    this.retrato = retratoInicial.apply(abertaEm);
  }

  /** Reconstitui somente sala ativa; lápides redigidas são resolvidas pela fachada. */
  Encontro(
      RepositorioDeSalas.Registro registro, Cenario cenario, Clock relogio, LimitesSala limites) {
    RepositorioDeSalas.Conteudo conteudo = Objects.requireNonNull(registro.conteudo());
    this.id = registro.id();
    this.resumoConvite = registro.resumoConvite();
    this.cenario = cenario;
    this.relogio = relogio;
    this.limites = limites;
    this.limitesDoEncontro = LimitesDoEncontro.PADRAO;
    this.abertaEm = registro.abertaEm();
    this.tipo = Tipo.valueOf(registro.tipo());
    this.terminaEm = null;
    this.persistidor = null;
    this.fotosEleitas = Map.of();
    this.consentimentoDeImagens = Set.of();
    this.avisoFinalEnviado = false;
    this.reservado = conteudo.reservado() == null ? null : participante(conteudo.reservado());
    this.ocupaVagaDesde = registro.ocupaVagaDesde();
    this.reivindicados.addAll(conteudo.reivindicados());
    Map<Assento, Participante> participantes = new EnumMap<>(Assento.class);
    conteudo
        .participantes()
        .forEach((assento, pessoa) -> participantes.put(assento, participante(pessoa)));
    this.faseNativa =
        (this.tipo == Tipo.PAREADA
                || this.reservado != null
                || participantes.containsKey(Assento.B))
            ? new AguardandoPresenca(
                this.ocupaVagaDesde != null ? this.ocupaVagaDesde : this.abertaEm,
                this.reivindicados)
            : new AguardandoConvidado(this.abertaEm);
    this.retrato =
        new Retrato(
            conteudo.estado(),
            participantes,
            Optional.ofNullable(registro.convite()).map(Convite::new),
            registro.ultimaAcao(),
            conteudo.ultimoContato(),
            Optional.empty());
  }

  private Encontro(
      EncontroGravado registro,
      Cenario cenario,
      Clock relogio,
      LimitesSala limites,
      LimitesDoEncontro limitesDoEncontro,
      Optional<Convite> conviteAberto,
      Map<Assento, RepositorioDeEncontros.Presenca> presencas,
      @Nullable Persistidor persistidor) {
    this.id = registro.id();
    this.resumoConvite = registro.conviteResumo().orElseGet(() -> Segredos.resumo(registro.id()));
    this.cenario = cenario;
    this.relogio = relogio;
    this.limites = limites;
    this.limitesDoEncontro = limitesDoEncontro;
    this.abertaEm = registro.abertoEm();
    this.tipo =
        registro.origem() == RepositorioDeEncontros.Origem.PUBLICO ? Tipo.PAREADA : Tipo.PRIVADA;
    this.terminaEm = registro.terminaEm().orElse(null);
    this.persistidor = persistidor;
    RetratoGravado gravado = registro.retrato();
    Map<ContaId, Optional<FotoId>> fotos = new HashMap<>();
    gravado.participantes().values().forEach(p -> fotos.put(p.conta(), p.fotoEleita()));
    this.fotosEleitas = Map.copyOf(fotos);
    this.consentimentoDeImagens = EnumSet.noneOf(Assento.class);
    this.consentimentoDeImagens.addAll(gravado.consentimentoDeImagens());
    this.ultimaFasePersistida = gravado.faseDoEncontro();
    this.ultimoEstadoPersistido = gravado.jogo();
    this.ultimaFaseNativaPersistida = gravado.faseNativa().orElse(null);
    this.ultimoConsentimentoPersistido = Set.copyOf(gravado.consentimentoDeImagens());
    this.avisoFinalEnviado = gravado.avisoFinalEnviado();
    this.ultimoAvisoPersistido = gravado.avisoFinalEnviado();
    this.ocupaVagaDesde =
        switch (tipo) {
          case PAREADA -> registro.abertoEm();
          case PRIVADA ->
              registro.terminaEm().map(t -> t.minus(limitesDoEncontro.duracao())).orElse(null);
          case ANONIMA -> null;
        };
    reivindicados.addAll(chegadasPersistidas(gravado.faseDoEncontro(), gravado.jogo()));
    Map<Assento, Instant> contatos = new EnumMap<>(Assento.class);
    presencas.forEach((assento, presenca) -> {
      if (presenca.chegouEm().isPresent()) {
        reivindicados.add(assento);
      }
      presenca.ultimoContato().ifPresent(instante -> contatos.put(assento, instante));
    });
    this.faseNativa =
        derivarFase(registro, presencas, reivindicados, limitesDoEncontro, relogio.instant());

    Map<Assento, Participante> participantes = new EnumMap<>(Assento.class);
    RetratoGravado.ParticipanteGravado pA = gravado.participantes().get(Assento.A);
    if (pA != null) {
      participantes.put(Assento.A, participante(pA));
    }
    RetratoGravado.ParticipanteGravado pB = gravado.participantes().get(Assento.B);
    this.reservado = pB == null ? null : participante(pB);
    if (pB != null && !(gravado.jogo().fase() instanceof Fase.AguardandoPar)) {
      participantes.put(Assento.B, this.reservado);
    }
    Optional<Encerramento> fim =
        registro
            .encerradoEm()
            .map(em ->
                new Encerramento(
                    motivoLegacyDeSql(registro.motivo().orElse("TEMPO_ESGOTADO")), em));
    Retrato inicial =
        new Retrato(
            gravado.jogo(), participantes, conviteAberto, registro.abertoEm(), contatos, fim);
    if (fim.isEmpty()
        && this.reservado != null
        && inicial.participante(Assento.B).isEmpty()
        && reivindicados.contains(Assento.B)) {
      Instant chegadaB =
          Optional.ofNullable(presencas.get(Assento.B))
              .flatMap(RepositorioDeEncontros.Presenca::chegouEm)
              .orElseGet(() -> contatos.getOrDefault(Assento.B, relogio.instant()));
      inicial = comBReservado(inicial, this.reservado.resumoToken(), chegadaB);
      Instant contatoB = contatos.get(Assento.B);
      if (contatoB != null) {
        inicial = inicial.comContato(Assento.B, contatoB);
      }
    }
    this.retrato = inicial;
  }

  private static FaseDoEncontro derivarFase(
      EncontroGravado registro,
      Map<Assento, RepositorioDeEncontros.Presenca> presencas,
      Set<Assento> chegadas,
      LimitesDoEncontro limitesDoEncontro,
      Instant agora) {
    RetratoGravado gravado = registro.retrato();
    Instant pareadoEm =
        switch (registro.origem()) {
          case PUBLICO -> registro.abertoEm();
          case PRIVADO ->
              registro
                  .terminaEm()
                  .map(t -> t.minus(limitesDoEncontro.duracao()))
                  .orElse(registro.abertoEm());
        };
    if (registro.encerradoEm().isPresent()) {
      if (gravado.faseNativa().isPresent() && gravado.faseNativa().get() instanceof Encerrado fim) {
        return fim;
      }
      return new Encerrado(
          motivoDominioDeSql(registro.motivo().orElse("TEMPO_ESGOTADO")),
          registro.encerradoEm().get(),
          Optional.empty());
    }
    if (gravado.faseNativa().isPresent()) {
      return switch (gravado.faseNativa().get()) {
        case AguardandoConvidado ag -> ag;
        case AguardandoPresenca ap -> {
          Set<Assento> presentes = EnumSet.noneOf(Assento.class);
          presentes.addAll(ap.presentes());
          presentes.addAll(chegadas);
          if (presentes.containsAll(Set.of(Assento.A, Assento.B))
              || !(gravado.jogo().fase() instanceof Fase.AguardandoPar)) {
            Instant inicio = inicioPorPresencas(presencas, ap.pareadoEm(), agora);
            yield new EmAndamento(inicio, Optional.empty());
          }
          yield new AguardandoPresenca(ap.pareadoEm(), presentes);
        }
        case EmAndamento em -> em;
        case Encerrado fim -> fim;
      };
    }
    if (registro.origem() == RepositorioDeEncontros.Origem.PRIVADO
        && !gravado.participantes().containsKey(Assento.B)
        && !chegadas.contains(Assento.B)) {
      return new AguardandoConvidado(registro.abertoEm());
    }
    if (chegadas.containsAll(Set.of(Assento.A, Assento.B))
        || !(gravado.jogo().fase() instanceof Fase.AguardandoPar)) {
      Instant inicio = inicioPorPresencas(presencas, pareadoEm, agora);
      Optional<PedidoDeEncerrar> pedido =
          gravado.pedidoDeEncerrar().map(p -> new PedidoDeEncerrar(p.de(), p.em()));
      return new EmAndamento(inicio, pedido);
    }
    return new AguardandoPresenca(pareadoEm, chegadas);
  }

  static FaseDoEncontro derivarFase(
      EncontroGravado registro,
      Map<Assento, RepositorioDeEncontros.Presenca> presencas,
      LimitesDoEncontro limitesDoEncontro,
      Instant agora) {
    Set<Assento> chegadas =
        chegadasPersistidas(registro.retrato().faseDoEncontro(), registro.retrato().jogo());
    presencas.forEach((assento, presenca) -> {
      if (presenca.chegouEm().isPresent()) {
        chegadas.add(assento);
      }
    });
    return derivarFase(registro, presencas, chegadas, limitesDoEncontro, agora);
  }

  private static Instant inicioPorPresencas(
      Map<Assento, RepositorioDeEncontros.Presenca> presencas, Instant minimo, Instant fallback) {
    Instant max = null;
    for (RepositorioDeEncontros.Presenca p : presencas.values()) {
      if (p.chegouEm().isPresent()) {
        Instant chegou = p.chegouEm().get();
        if (max == null || chegou.isAfter(max)) {
          max = chegou;
        }
      }
    }
    Instant base = max != null ? max : fallback;
    return base.isBefore(minimo) ? minimo : base;
  }

  static bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivoDominioDeSql(
      String motivoSql) {
    return switch (motivoSql) {
      case "CANCELADA", "CANCELADO", "CONTA_EXCLUIDA" ->
          bipotheking.net.duora.encontro.dominio.MotivoEncerramento.CANCELADO;
      case "TEMPO_ESGOTADO" ->
          bipotheking.net.duora.encontro.dominio.MotivoEncerramento.TEMPO_ESGOTADO;
      case "ACORDO" -> bipotheking.net.duora.encontro.dominio.MotivoEncerramento.ACORDO;
      case "SAIU" -> bipotheking.net.duora.encontro.dominio.MotivoEncerramento.SAIU;
      case "DENUNCIA" -> bipotheking.net.duora.encontro.dominio.MotivoEncerramento.DENUNCIA;
      case "BLOQUEIO" -> bipotheking.net.duora.encontro.dominio.MotivoEncerramento.BLOQUEIO;
      case "SUSPENSAO" -> bipotheking.net.duora.encontro.dominio.MotivoEncerramento.SUSPENSAO;
      case "BANIMENTO" -> bipotheking.net.duora.encontro.dominio.MotivoEncerramento.BANIMENTO;
      case "CONVITE_EXPIROU" ->
          bipotheking.net.duora.encontro.dominio.MotivoEncerramento.CONVITE_EXPIROU;
      default -> bipotheking.net.duora.encontro.dominio.MotivoEncerramento.CANCELADO;
    };
  }

  private static String sqlMotivo(
      bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivo) {
    return motivo == bipotheking.net.duora.encontro.dominio.MotivoEncerramento.CANCELADO
        ? "CANCELADA"
        : motivo.name();
  }

  static RetratoDoEncontro retratoParaPrazo(
      EncontroGravado registro,
      Map<Assento, RepositorioDeEncontros.Presenca> presencas,
      LimitesDoEncontro limitesDoEncontro,
      Instant agora) {
    RetratoGravado gravado = registro.retrato();
    return new RetratoDoEncontro(
        derivarFase(registro, presencas, limitesDoEncontro, agora),
        gravado.jogo(),
        gravado.participantes(),
        gravado.consentimentoDeImagens());
  }

  static RetratoDoEncontro vencerSePreciso(
      RepositorioDeEncontros.Origem origem,
      RetratoDoEncontro antes,
      Instant agora,
      LimitesDoEncontro limitesDoEncontro,
      LimitesSala limites,
      @Nullable Instant terminaEmLegado) {
    boolean ignorarAusenciaPrivada =
        origem == RepositorioDeEncontros.Origem.PRIVADO
            && antes.fase() instanceof AguardandoPresenca ap
            && ap.presentes().contains(Assento.B)
            && !ap.presentes().contains(Assento.A);
    if (!ignorarAusenciaPrivada) {
      RetratoDoEncontro depois =
          RegrasDoEncontro.vencer(antes, agora, limitesDoEncontro, limites.prazoParaEntrar());
      if (!depois.equals(antes)) {
        return depois;
      }
    }
    if (antes.fase() instanceof AguardandoPresenca
        && terminaEmLegado != null
        && !agora.isBefore(terminaEmLegado)) {
      return antes.comFase(
          new Encerrado(
              bipotheking.net.duora.encontro.dominio.MotivoEncerramento.TEMPO_ESGOTADO,
              terminaEmLegado,
              Optional.empty()));
    }
    return antes;
  }

  static Encontro gravado(
      EncontroGravado registro,
      Cenario cenario,
      Clock relogio,
      LimitesSala limites,
      LimitesDoEncontro limitesDoEncontro,
      Optional<Convite> conviteAberto,
      Map<Assento, RepositorioDeEncontros.Presenca> presencas,
      @Nullable Persistidor persistidor) {
    return new Encontro(
        registro,
        cenario,
        relogio,
        limites,
        limitesDoEncontro,
        conviteAberto,
        presencas,
        persistidor);
  }

  /** Exporta o aggregate inteiro, redigindo conteúdo e contas assim que houver encerramento. */
  RepositorioDeSalas.Registro registro() {
    trava.lock();
    try {
      Retrato atual = retratoVigente(relogio.instant());
      Map<Assento, String> emitidos = new EnumMap<>(Assento.class);
      Map<Assento, RepositorioDeSalas.Pessoa> participantes = new EnumMap<>(Assento.class);
      atual
          .participantes()
          .forEach((assento, p) -> {
            participantes.put(assento, pessoa(p));
            if (tipo == Tipo.ANONIMA || reivindicados.contains(assento)) {
              emitidos.put(assento, p.resumoToken());
            }
          });
      Encerramento fim = atual.encerramento().orElse(null);
      RepositorioDeSalas.Conteudo conteudo =
          fim == null
              ? new RepositorioDeSalas.Conteudo(
                  atual.estado(),
                  participantes,
                  reservado == null ? null : pessoa(reservado),
                  reivindicados,
                  atual.ultimoContato())
              : null;
      return new RepositorioDeSalas.Registro(
          id,
          tipo.name(),
          cenario.id(),
          abertaEm,
          atual.ultimaAcao(),
          ocupaVagaDesde,
          resumoConvite,
          fim == null ? atual.convite().map(Convite::valor).orElse(null) : null,
          fim == null ? null : fim.em(),
          fim == null ? null : fim.motivo().name(),
          conteudo,
          emitidos);
    } finally {
      trava.unlock();
    }
  }

  private static RepositorioDeSalas.Pessoa pessoa(Participante participante) {
    return new RepositorioDeSalas.Pessoa(
        participante.assento(),
        participante.apelido().valor(),
        participante.resumoToken(),
        participante.conta() == null ? null : participante.conta().valor());
  }

  private static Participante participante(RepositorioDeSalas.Pessoa pessoa) {
    return new Participante(
        pessoa.assento(),
        Apelido.de(pessoa.apelido()),
        pessoa.resumoToken(),
        pessoa.conta() == null ? null : new ContaId(pessoa.conta()));
  }

  private static Participante participante(RetratoGravado.ParticipanteGravado pessoa) {
    return new Participante(
        pessoa.assento(),
        Apelido.de(pessoa.apelido()),
        Segredos.resumo(Segredos.novoToken(Segredos.BYTES_ASSENTO)),
        pessoa.conta());
  }

  private static Set<Assento> chegadasPersistidas(String faseDoEncontro, Estado jogo) {
    return switch (faseDoEncontro) {
      case "AGUARDANDO_CONVIDADO:A", "AGUARDANDO_PRESENCA:A" -> EnumSet.of(Assento.A);
      case "AGUARDANDO_PRESENCA:B", "EM_ANDAMENTO:B" -> EnumSet.of(Assento.B);
      case "EM_ANDAMENTO" -> EnumSet.allOf(Assento.class);
      default ->
          jogo.fase() instanceof Fase.AguardandoPar
              ? EnumSet.noneOf(Assento.class)
              : EnumSet.allOf(Assento.class);
    };
  }

  /**
   * Encontro ligada a duas contas: A sentado e B reservado, os dois com tokens descartados até
   * reivindicarem o assento. Sem convite; o resumo da visão vem de um convite que ninguém recebe.
   */
  static Encontro pareada(
      String id,
      Participante criador,
      Participante reservado,
      Cenario cenario,
      Clock relogio,
      LimitesSala limites) {
    return new Encontro(
        id,
        Convite.novo().resumo(),
        cenario,
        relogio,
        limites,
        Tipo.PAREADA,
        reservado,
        abertaEm -> Retrato.reservado(criador, abertaEm, Optional.empty()));
  }

  /**
   * Encontro de um convite privado: A (a conta que criou) com token descartado até reivindicar, e B
   * vago até alguém entrar pelo convite. A visão de A em espera traz o convite.
   */
  static Encontro privada(
      String id,
      Participante criador,
      Convite convite,
      Cenario cenario,
      Clock relogio,
      LimitesSala limites) {
    return new Encontro(
        id,
        convite.resumo(),
        cenario,
        relogio,
        limites,
        Tipo.PRIVADA,
        null,
        abertaEm -> Retrato.reservado(criador, abertaEm, Optional.of(convite)));
  }

  /** O token novo de quem reivindicou e o resumo do anterior, que sai do índice. */
  record Reivindicacao(Optional<String> resumoAnterior, Visao visao) {}

  String id() {
    return id;
  }

  /** Ligada a contas (pareada ou privada), e não do terraço anônimo. */
  boolean deContas() {
    return tipo != Tipo.ANONIMA;
  }

  /** Desde quando ocupa vaga de encontro: a pareada desde a abertura, a privada desde a entrada. */
  Optional<Instant> ocupaVagaDesde() {
    return Optional.ofNullable(ocupaVagaDesde);
  }

  /** A conta que criou a sala ligada a contas; vazio no anônimo. */
  Optional<ContaId> contaDoCriador() {
    return retrato.participante(Assento.A).map(Participante::conta);
  }

  /** Privada, aberta e ainda sem convidado: o convite dela vale. */
  boolean aguardandoConvidado() {
    return tipo == Tipo.PRIVADA && reservado == null && ativa();
  }

  /**
   * Reserva B para o convidado da sala privada; o convite deixa de valer e sai da visão de A. Conta
   * como ação: a expiração recomeça daqui. B entra no jogo quando reivindicar o assento.
   *
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@code CONVITE_INVALIDO} se a sala não é
   *     privada, está encerrada ou já tem convidado
   */
  void receberConvidado(Participante convidado) {
    trava.lock();
    try {
      Instant agora = relogio.instant();
      Retrato atual = retratoVigente(agora);
      if (tipo != Tipo.PRIVADA || reservado != null || atual.encerramento().isPresent()) {
        throw CodigoSala.CONVITE_INVALIDO.erro();
      }
      reservado = convidado;
      ocupaVagaDesde = agora;
      retrato = atual.semConvite(agora);
    } finally {
      trava.unlock();
    }
    LOG.info("Encontro {}: convidado reservado", id);
  }

  /** Se a conta tem assento nesta sala, reivindicado ou não. */
  boolean daConta(ContaId conta) {
    return assentoDaConta(retrato, conta).isPresent();
  }

  /** Se a conta já reivindicou o assento dela. */
  boolean presente(ContaId conta) {
    trava.lock();
    try {
      return assentoDaConta(retrato, conta).map(reivindicados::contains).orElse(false);
    } finally {
      trava.unlock();
    }
  }

  /**
   * Registra a presença pela identidade da conta. B reservado entra no jogo sem trocar o resumo
   * persistido nem gerar segredo de assento; a conta continua sendo a única credencial deste fluxo.
   */
  Assento entrarComConta(ContaId conta) {
    trava.lock();
    try {
      Instant agora = relogio.instant();
      Retrato atual = exigirAberta(agora);
      Assento assento =
          assentoDaConta(atual, conta).orElseThrow(CodigoEncontro.FORA_DE_ENCONTRO::erro);
      atual = comAberturaAvancada(atual, agora);
      if (atual.participante(assento).isEmpty()) {
        atual = comBReservado(atual, Objects.requireNonNull(reservado).resumoToken(), agora);
      } else {
        atual = atual.comContato(assento, agora);
      }
      retrato = atual;
      reivindicados.add(assento);
      registrarPresencaNaFase(atual, assento, agora);
      return assento;
    } finally {
      trava.unlock();
    }
  }

  /**
   * Consulta somente leitura pela conta autenticada: calcula a visão com abertura e presença local
   * em memória, sem acionar gravação em {@code encontro}. Se venceu no instante {@code agora},
   * encerra o encontro e devolve vazio.
   */
  Optional<Visao> consultarSomenteLeitura(ContaId conta) {
    Instant agora;
    Retrato atual;
    Assento assento;
    trava.lock();
    try {
      agora = relogio.instant();
      atual = retratoVigente(agora);
      if (atual.encerramento().isPresent()) {
        return Optional.empty();
      }
      assento = assentoDaConta(atual, conta).orElseThrow(CodigoEncontro.FORA_DE_ENCONTRO::erro);
      atual = comAberturaAvancada(atual, agora);
      if (atual.participante(assento).isEmpty()) {
        atual = comBReservado(atual, Objects.requireNonNull(reservado).resumoToken(), agora);
      } else {
        atual = atual.comContato(assento, agora);
      }
      reivindicados.add(assento);
      registrarPresencaNaFase(atual, assento, agora);
      retrato = atual;
      return Optional.of(visao(atual, assento, agora));
    } finally {
      trava.unlock();
    }
  }

  /**
   * Troca o token do assento da conta pelo do resumo dado; na primeira vez de B, B entra no jogo.
   * Encontro encerrado ou conta de fora: {@code ENCONTRO_INEXISTENTE}.
   */
  Reivindicacao reivindicar(ContaId conta, String resumoNovo) {
    Instant agora;
    Retrato atual;
    Assento assento;
    Optional<String> anterior;
    trava.lock();
    try {
      agora = relogio.instant();
      atual = retratoVigente(agora);
      if (atual.encerramento().isPresent()) {
        throw CodigoSala.ENCONTRO_INEXISTENTE.erro();
      }
      assento = assentoDaConta(atual, conta).orElseThrow(CodigoSala.ENCONTRO_INEXISTENTE::erro);
      atual = comAberturaAvancada(atual, agora);
      Optional<Participante> sentado = atual.participante(assento);
      anterior = sentado.map(Participante::resumoToken);
      if (sentado.isPresent()) {
        atual = atual.comResumo(assento, resumoNovo).comContato(assento, agora);
      } else {
        atual = comBReservado(atual, resumoNovo, agora);
      }
      boolean primeiraChegada = !reivindicados.contains(assento);
      reivindicados.add(assento);
      registrarPresencaNaFase(atual, assento, agora);
      publicar(atual, primeiraChegada || precisavaPersistir(atual), agora, false);
      return new Reivindicacao(anterior, visao(atual, assento, agora));
    } finally {
      trava.unlock();
    }
  }

  /** B reservado entra no jogo com o token novo. Chamar com o lock. */
  private Retrato comBReservado(Retrato atual, String resumoNovo, Instant agora) {
    Participante vaga = Objects.requireNonNull(reservado);
    Participante parceiro =
        new Participante(vaga.assento(), vaga.apelido(), resumoNovo, vaga.conta());
    Estado estado = aceitoOuFalha(Regras.parceiroEntrou(cenario, atual.estado(), agora));
    return comAberturaAvancada(atual.comParceiro(parceiro, estado, agora), agora);
  }

  private Optional<Assento> assentoDaConta(Retrato atual, ContaId conta) {
    Optional<Assento> sentado =
        atual.participantes().values().stream()
            .filter(p -> conta.equals(p.conta()))
            .map(Participante::assento)
            .findFirst();
    Participante vaga = reservado;
    if (sentado.isPresent() || vaga == null || !conta.equals(vaga.conta())) {
      return sentado;
    }
    return Optional.of(vaga.assento());
  }

  /** O id que a visão expõe: só a sala ligada a contas tem encontro. */
  private @Nullable String encontroId() {
    return deContas() ? id : null;
  }

  /** Fixo desde a criação; lido sem a trava. */
  Cenario cenario() {
    return cenario;
  }

  /** Chave da sala no índice de convites; guardada para a remoção ser direta. */
  String resumoConvite() {
    return resumoConvite;
  }

  /** Aberta e dentro do prazo de inatividade. */
  boolean ativa() {
    trava.lock();
    try {
      return retratoVigente(relogio.instant()).encerramento().isEmpty();
    } finally {
      trava.unlock();
    }
  }

  /** Consulta: registra presença e avança a abertura pelo tempo; não renova a expiração. */
  Visao consultar(Assento quem) {
    Instant agora;
    Retrato atual;
    trava.lock();
    try {
      agora = relogio.instant();
      atual = comAberturaAvancada(exigirAberta(agora), agora).comContato(quem, agora);
      retrato = atual;
    } finally {
      trava.unlock();
    }
    return Visao.de(cenario, atual, resumoConvite, quem, agora, limites, encontroId());
  }

  /** Convite já usado ou de sala encerrada não vale mais. */
  Visao entrar(Participante parceiro) {
    Instant agora;
    Retrato atual;
    trava.lock();
    try {
      agora = relogio.instant();
      atual = retratoVigente(agora);
      if (atual.encerramento().isPresent() || atual.participante(parceiro.assento()).isPresent()) {
        throw new ErroApi(Codigo.CONVITE_INVALIDO, "Este convite não vale mais.");
      }
      atual = comAberturaAvancada(atual, agora);
      Estado estado = aceitoOuFalha(Regras.parceiroEntrou(cenario, atual.estado(), agora));
      atual = comAberturaAvancada(atual.comParceiro(parceiro, estado, agora), agora);
      retrato = atual;
    } finally {
      trava.unlock();
    }
    LOG.info("Encontro {}: parceiro entrou", id);
    return Visao.de(
        cenario, atual, resumoConvite, parceiro.assento(), agora, limites, encontroId());
  }

  Visao colocar(Assento quem, Peca peca, Optional<Lugar> destino, long versaoEsperada) {
    return agir(
        quem,
        (estado, agora) -> Regras.colocar(cenario, estado, quem, peca, destino, versaoEsperada));
  }

  Visao sinalizar(Assento quem, Peca peca, Lugar destino) {
    return agir(
        quem, (estado, agora) -> Regras.sinalizar(cenario, estado, quem, peca, destino, agora));
  }

  Visao confirmar(Assento quem, boolean pronto, long versao) {
    return agir(quem, (estado, agora) -> Regras.confirmar(cenario, estado, quem, pronto, versao));
  }

  Visao pedirAjuste(Assento quem) {
    return agir(quem, (estado, agora) -> Regras.pedirAjuste(cenario, estado, quem));
  }

  Visao recusarAjuste(Assento quem) {
    return agir(quem, (estado, agora) -> Regras.recusarAjuste(cenario, estado, quem));
  }

  Visao tocarAbertura(Assento quem) {
    return agir(quem, (estado, agora) -> Regras.tocarAbertura(cenario, estado, quem, agora));
  }

  Visao pedirEncerramento(Assento quem) {
    trava.lock();
    try {
      return aplicarPedidoEncerramento(quem);
    } finally {
      trava.unlock();
    }
  }

  private Visao aplicarPedidoEncerramento(Assento quem) {
    Instant agora = relogio.instant();
    Retrato base = comAberturaAvancada(exigirAberta(agora), agora).comContato(quem, agora);
    return switch (RegrasDoEncontro.pedirEncerramento(
        retratoDoEncontro(base), quem, agora, limitesDoEncontro)) {
      case DecisaoDoEncontro.Aceita(RetratoDoEncontro novo) -> {
        this.faseNativa = novo.fase();
        publicar(base, true, agora, true);
        yield visao(base, quem, agora);
      }
      case DecisaoDoEncontro.Recusada _ -> throw CodigoEncontro.ACAO_DE_ENCONTRO_INVALIDA.erro();
    };
  }

  Optional<Visao> responderPedido(Assento quem, boolean aceito) {
    trava.lock();
    try {
      return aplicarRespostaPedido(quem, aceito);
    } finally {
      trava.unlock();
    }
  }

  private Optional<Visao> aplicarRespostaPedido(Assento quem, boolean aceito) {
    Instant agora = relogio.instant();
    Retrato base = comAberturaAvancada(exigirAberta(agora), agora).comContato(quem, agora);
    return switch (RegrasDoEncontro.responderPedido(
        retratoDoEncontro(base), quem, aceito, agora, limitesDoEncontro)) {
      case DecisaoDoEncontro.Aceita(RetratoDoEncontro novo) -> {
        if (novo.fase() instanceof Encerrado fim) {
          encerrarInterno(base, fim, sqlMotivo(fim.motivo()), Optional.empty(), false, false);
          yield Optional.empty();
        }
        this.faseNativa = novo.fase();
        publicar(base, true, agora, true);
        yield Optional.of(visao(base, quem, agora));
      }
      case DecisaoDoEncontro.Recusada _ -> throw CodigoEncontro.ACAO_DE_ENCONTRO_INVALIDA.erro();
    };
  }

  Visao consentirImagens(Assento quem, boolean aceito) {
    trava.lock();
    try {
      return aplicarConsentimentoDeImagens(quem, aceito);
    } finally {
      trava.unlock();
    }
  }

  private Visao aplicarConsentimentoDeImagens(Assento quem, boolean aceito) {
    Instant agora = relogio.instant();
    Retrato base = comAberturaAvancada(exigirAberta(agora), agora).comContato(quem, agora);
    return switch (RegrasDoEncontro.consentirImagens(
        retratoDoEncontro(base), quem, aceito, agora, limitesDoEncontro)) {
      case DecisaoDoEncontro.Aceita(RetratoDoEncontro novo) -> {
        if (!consentimentoDeImagens.equals(novo.consentimentoDeImagens())) {
          consentimentoDeImagens.clear();
          consentimentoDeImagens.addAll(novo.consentimentoDeImagens());
          publicar(base, true, agora, true);
        }
        yield visao(base, quem, agora);
      }
      case DecisaoDoEncontro.Recusada _ -> throw CodigoEncontro.ACAO_DE_ENCONTRO_INVALIDA.erro();
    };
  }

  /** Encerra a sala para as duas pessoas. Sair de sala já encerrada não muda nada. */
  void sair() {
    encerrar(MotivoEncerramento.SAIU);
  }

  void sair(ContaId conta) {
    trava.lock();
    try {
      Instant agora = relogio.instant();
      Retrato atual = retratoVigente(agora);
      if (atual.encerramento().isPresent() || faseNativa instanceof Encerrado) {
        return;
      }
      Assento quem =
          assentoDaConta(atual, conta).orElseThrow(CodigoEncontro.FORA_DE_ENCONTRO::erro);
      switch (RegrasDoEncontro.sair(retratoDoEncontro(atual), quem, agora)) {
        case DecisaoDoEncontro.Aceita(RetratoDoEncontro novo) -> {
          Encerrado fim = (Encerrado) novo.fase();
          encerrarInterno(atual, fim, "SAIU", Optional.of(conta), false, false);
        }
        case DecisaoDoEncontro.Recusada _ -> {}
      }
    } finally {
      trava.unlock();
    }
  }

  void encerrarPor(
      ContaId quemConta, bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivo) {
    trava.lock();
    try {
      Instant agora = relogio.instant();
      Retrato atual = retratoVigente(agora);
      if (atual.encerramento().isPresent() || faseNativa instanceof Encerrado) {
        return;
      }
      Optional<Assento> quemAssento = assentoDaConta(atual, quemConta);
      switch (RegrasDoEncontro.encerrarPor(retratoDoEncontro(atual), motivo, quemAssento, agora)) {
        case DecisaoDoEncontro.Aceita(RetratoDoEncontro novo) -> {
          Encerrado fim = (Encerrado) novo.fase();
          encerrarInterno(atual, fim, sqlMotivo(motivo), Optional.of(quemConta), false, false);
        }
        case DecisaoDoEncontro.Recusada _ -> {}
      }
    } finally {
      trava.unlock();
    }
  }

  /** Encerra sem jogo (ninguém chegou no prazo). Cancelar sala já encerrada não muda nada. */
  void cancelar() {
    encerrar(MotivoEncerramento.CANCELADA, true);
  }

  void verificarTempo() {
    trava.lock();
    try {
      Instant agora = relogio.instant();
      Retrato atual = retrato;
      if (atual.encerramento().isPresent() || faseNativa instanceof Encerrado) {
        return;
      }
      boolean avisoNovo =
          !avisoFinalEnviado && RegrasDoEncontro.emAvisoFinal(faseNativa, agora, limitesDoEncontro);
      RetratoDoEncontro antes = retratoDoEncontro(atual);
      RetratoDoEncontro depois =
          vencerSePreciso(
              tipo == Tipo.PRIVADA
                  ? RepositorioDeEncontros.Origem.PRIVADO
                  : RepositorioDeEncontros.Origem.PUBLICO,
              antes,
              agora,
              limitesDoEncontro,
              limites,
              terminaEm);
      if (!depois.equals(antes)) {
        if (depois.fase() instanceof Encerrado fim) {
          encerrarInterno(atual, fim, sqlMotivo(fim.motivo()), Optional.empty(), false, false);
          return;
        }
        this.faseNativa = depois.fase();
        if (avisoNovo) {
          this.avisoFinalEnviado = true;
        }
        persistirMudancasDeTempo(atual, agora, avisoNovo);
        return;
      }
      if (avisoNovo) {
        this.avisoFinalEnviado = true;
        persistirMudancasDeTempo(atual, agora, true);
      }
    } finally {
      trava.unlock();
    }
  }

  void encerrar(MotivoEncerramento motivo) {
    encerrar(motivo, false);
  }

  /**
   * Persiste um encerramento já decidido pelas regras de prazo, sem recalcular contra o relógio.
   */
  void expirar(Encerrado fim) {
    trava.lock();
    try {
      if (retrato.encerramento().isPresent() || faseNativa instanceof Encerrado) {
        return;
      }
      encerrarInterno(retrato, fim, sqlMotivo(fim.motivo()), Optional.empty(), false, false);
    } finally {
      trava.unlock();
    }
  }

  private void encerrar(MotivoEncerramento motivo, boolean silencioso) {
    trava.lock();
    try {
      Instant agora = relogio.instant();
      Retrato atual = retratoVigente(agora);
      if (atual.encerramento().isEmpty()) {
        encerrarInterno(atual, motivo, agora, silencioso, false);
      }
    } finally {
      trava.unlock();
    }
  }

  void encerrarPorExclusao(ContaId excluida) {
    trava.lock();
    try {
      this.contaRedigida = excluida;
      Instant agora = relogio.instant();
      Retrato atual = retratoVigente(agora);
      if (atual.encerramento().isEmpty()) {
        encerrarInterno(atual, MotivoEncerramento.CONTA_EXCLUIDA, agora, false, true);
      }
    } finally {
      trava.unlock();
    }
  }

  /**
   * Aplica a regra sob o lock; o instante é lido já com o lock, para nunca voltar no tempo. A
   * abertura avança antes da regra (que vê a abertura vigente) e depois dela. Write-through grava
   * antes de publicar o novo retrato em memória.
   */
  private Visao agir(Assento quem, BiFunction<Estado, Instant, Decisao> regra) {
    trava.lock();
    try {
      return aplicarRegra(quem, regra);
    } finally {
      trava.unlock();
    }
  }

  private Visao aplicarRegra(Assento quem, BiFunction<Estado, Instant, Decisao> regra) {
    Instant agora = relogio.instant();
    Retrato base = comAberturaAvancada(exigirAberta(agora), agora).comContato(quem, agora);
    return switch (regra.apply(base.estado(), agora)) {
      case Decisao.Aceita(Estado novo) -> {
        Retrato atual = comAberturaAvancada(base.comAcao(novo, agora), agora);
        publicar(atual, precisavaPersistir(atual), agora, true);
        yield visao(atual, quem, agora);
      }
      case Decisao.Recusada(Recusa recusa) -> {
        if (!deContas()) {
          retrato = base;
        }
        throw recusar(recusa, base, quem, agora);
      }
    };
  }

  private void publicar(Retrato novo, boolean gravar, Instant agora, boolean emitirEstado) {
    if (gravar && persistidor != null) {
      boolean avisoNovo =
          deContas()
              && !avisoFinalEnviado
              && RegrasDoEncontro.emAvisoFinal(faseNativa, agora, limitesDoEncontro);
      if (avisoNovo) {
        this.avisoFinalEnviado = true;
      }
      gravarAtualizacao(novo, agora, avisoNovo, emitirEstado && deContas());
    }
    this.retrato = novo;
  }

  private void persistirMudancasDeTempo(Retrato atual, Instant agora, boolean avisoNovo) {
    if (persistidor == null) {
      return;
    }
    gravarAtualizacao(atual, agora, avisoNovo, true);
  }

  private void gravarAtualizacao(
      Retrato atual, Instant agora, boolean avisoNovo, boolean emitirEstado) {
    Persistidor alvo = Objects.requireNonNull(persistidor);
    RetratoGravado gravado = retratoGravado(atual);
    alvo.salvar(gravado);
    this.ultimaFasePersistida = gravado.faseDoEncontro();
    this.ultimoEstadoPersistido = gravado.jogo();
    this.ultimaFaseNativaPersistida = gravado.faseNativa().orElse(null);
    this.ultimoConsentimentoPersistido = gravado.consentimentoDeImagens();
    this.ultimoAvisoPersistido = gravado.avisoFinalEnviado();
    if (avisoNovo) {
      alvo.avisar(gravado, (int) limitesDoEncontro.aviso().toSeconds());
    }
    if (emitirEstado) {
      alvo.publicarEstado(gravado, assento -> visao(atual, assento, agora));
    }
  }

  private boolean precisavaPersistir(Retrato novo) {
    if (persistidor == null) {
      return false;
    }
    String novaFase = faseDoEncontro(novo);
    return !novaFase.equals(ultimaFasePersistida)
        || !novo.estado().equals(ultimoEstadoPersistido)
        || !Objects.equals(faseNativa, ultimaFaseNativaPersistida)
        || !Objects.equals(consentimentoDeImagens, ultimoConsentimentoPersistido)
        || avisoFinalEnviado != ultimoAvisoPersistido;
  }

  private Retrato encerrarInterno(
      Retrato atual,
      MotivoEncerramento motivoLegacy,
      Instant em,
      boolean silencioso,
      boolean legadoExclusao) {
    bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivoDominio =
        motivoDominioDeSql(motivoLegacy.name());
    Encerrado fim = new Encerrado(motivoDominio, em, Optional.empty());
    return persistirEncerramento(
        atual,
        motivoLegacy,
        fim,
        motivoLegacy.name(),
        Optional.empty(),
        silencioso,
        legadoExclusao);
  }

  private Retrato encerrarInterno(
      Retrato atual,
      Encerrado fim,
      String motivoSql,
      Optional<ContaId> quemConta,
      boolean silencioso,
      boolean legadoExclusao) {
    return persistirEncerramento(
        atual, motivoLegacyDe(fim.motivo()), fim, motivoSql, quemConta, silencioso, legadoExclusao);
  }

  private Retrato persistirEncerramento(
      Retrato atual,
      MotivoEncerramento legacy,
      Encerrado fim,
      String motivoSql,
      Optional<ContaId> quemConta,
      boolean silencioso,
      boolean legadoExclusao) {
    this.faseNativa = fim;
    Retrato fechado = atual.encerrado(legacy, fim.em());
    if (persistidor != null) {
      RetratoGravado gravado = retratoGravado(fechado);
      persistidor.encerrar(gravado, fim.em(), motivoSql);
      this.ultimaFasePersistida = "ENCERRADO";
      this.ultimaFaseNativaPersistida = fim;
      if (!silencioso && deContas()) {
        persistidor.publicarEncerramento(
            gravado, fim.motivo(), quemConta, fim.em(), contaRedigida, legadoExclusao);
      }
    }
    this.retrato = fechado;
    LOG.info("Encontro {} encerrada: {}", id, motivoSql);
    return fechado;
  }

  static MotivoEncerramento motivoLegacyDeSql(String motivoSql) {
    return switch (motivoSql) {
      case "CONTA_EXCLUIDA" -> MotivoEncerramento.CONTA_EXCLUIDA;
      case "EXPIROU" -> MotivoEncerramento.EXPIROU;
      default -> motivoLegacyDe(motivoDominioDeSql(motivoSql));
    };
  }

  private static MotivoEncerramento motivoLegacyDe(
      bipotheking.net.duora.encontro.dominio.MotivoEncerramento motivo) {
    return switch (motivo) {
      case TEMPO_ESGOTADO -> MotivoEncerramento.TEMPO_ESGOTADO;
      case SAIU -> MotivoEncerramento.SAIU;
      case CONVITE_EXPIROU -> MotivoEncerramento.CONVITE_EXPIROU;
      case CANCELADO, ACORDO, DENUNCIA, BLOQUEIO, SUSPENSAO, BANIMENTO ->
          MotivoEncerramento.CANCELADA;
    };
  }

  private RetratoGravado retratoGravado(Retrato r) {
    Map<Assento, RetratoGravado.ParticipanteGravado> participantes = participantesGravados(r);
    Optional<RetratoGravado.PedidoDeEncerrarGravado> pedido =
        (faseNativa instanceof EmAndamento em)
            ? em.pedido().map(p -> new RetratoGravado.PedidoDeEncerrarGravado(p.de(), p.em()))
            : Optional.empty();
    return new RetratoGravado(
        faseDoEncontro(r),
        r.estado(),
        participantes,
        pedido,
        consentimentoDeImagens,
        deContas() ? Optional.of(faseNativa) : Optional.empty(),
        deContas() && avisoFinalEnviado);
  }

  private Map<Assento, RetratoGravado.ParticipanteGravado> participantesGravados(Retrato r) {
    Map<Assento, RetratoGravado.ParticipanteGravado> participantes = new EnumMap<>(Assento.class);
    r.participantes().forEach((assento, p) -> participantes.put(assento, participanteGravado(p)));
    Participante vaga = reservado;
    if (vaga != null && !participantes.containsKey(vaga.assento())) {
      participantes.put(vaga.assento(), participanteGravado(vaga));
    }
    return participantes;
  }

  private RetratoDoEncontro retratoDoEncontro(Retrato atual) {
    return new RetratoDoEncontro(
        faseNativa, atual.estado(), participantesGravados(atual), consentimentoDeImagens);
  }

  private void registrarPresencaNaFase(Retrato atual, Assento assento, Instant agora) {
    if (deContas()
        && !(faseNativa instanceof Encerrado)
        && RegrasDoEncontro.registrarPresenca(retratoDoEncontro(atual), assento, agora)
            instanceof DecisaoDoEncontro.Aceita(RetratoDoEncontro novo)) {
      this.faseNativa = novo.fase();
    }
  }

  private Visao visao(Retrato atual, Assento quem, Instant agora) {
    return Visao.de(
        cenario,
        atual,
        resumoConvite,
        quem,
        agora,
        limites,
        encontroId(),
        visaoEncontro(quem, agora),
        fotoBorradaDoParceiro(atual, quem.parceiro()),
        visaoImagens(quem));
  }

  private Visao.@Nullable VisaoImagens visaoImagens(Assento quem) {
    if (!deContas()) {
      return null;
    }
    boolean voce = consentimentoDeImagens.contains(quem);
    boolean parceiro = consentimentoDeImagens.contains(quem.parceiro());
    return new Visao.VisaoImagens(voce, parceiro, voce && parceiro);
  }

  private @Nullable String fotoBorradaDoParceiro(Retrato atual, Assento outro) {
    if (!deContas()) {
      return null;
    }
    return atual
        .participante(outro)
        .map(Participante::conta)
        .filter(conta -> !conta.equals(contaRedigida))
        .flatMap(conta -> fotosEleitas.getOrDefault(conta, Optional.empty()))
        .map(UrlDaFoto::borrada)
        .orElse(null);
  }

  private Visao.@Nullable VisaoEncontro visaoEncontro(Assento quem, Instant agora) {
    if (!deContas()) {
      return null;
    }
    Instant termino = RegrasDoEncontro.terminaEm(faseNativa, limitesDoEncontro).orElse(null);
    boolean aviso =
        avisoFinalEnviado || RegrasDoEncontro.emAvisoFinal(faseNativa, agora, limitesDoEncontro);
    Visao.VisaoPedidoDeEncerrar pedidoVisivel = null;
    if (faseNativa instanceof EmAndamento em && em.pedido().isPresent()) {
      PedidoDeEncerrar pedido = em.pedido().get();
      if (agora.isBefore(pedido.em().plus(limitesDoEncontro.pedidoDeEncerrar()))) {
        pedidoVisivel = new Visao.VisaoPedidoDeEncerrar(pedido.de() == quem);
      }
    }
    return new Visao.VisaoEncontro(id, termino, aviso, pedidoVisivel);
  }

  private RetratoGravado.ParticipanteGravado participanteGravado(Participante p) {
    ContaId conta = Objects.requireNonNull(p.conta());
    boolean redigir = conta.equals(contaRedigida);
    String apelido = redigir ? "Conta excluída" : p.apelido().valor();
    Optional<FotoId> foto =
        redigir ? Optional.empty() : fotosEleitas.getOrDefault(conta, Optional.empty());
    return new RetratoGravado.ParticipanteGravado(p.assento(), conta, apelido, foto);
  }

  private String faseDoEncontro(Retrato r) {
    if (r.encerramento().isPresent()) {
      return "ENCERRADO";
    }
    if (tipo == Tipo.PRIVADA && reservado == null && r.participante(Assento.B).isEmpty()) {
      return reivindicados.contains(Assento.A) ? "AGUARDANDO_CONVIDADO:A" : "AGUARDANDO_CONVIDADO";
    }
    if (r.estado().fase() instanceof Fase.AguardandoPar) {
      if (reivindicados.contains(Assento.A) && reivindicados.contains(Assento.B)) {
        return "EM_ANDAMENTO";
      }
      if (reivindicados.contains(Assento.A)) {
        return "AGUARDANDO_PRESENCA:A";
      }
      if (reivindicados.contains(Assento.B)) {
        return "AGUARDANDO_PRESENCA:B";
      }
      return "AGUARDANDO_PRESENCA";
    }
    return reivindicados.contains(Assento.A) ? "EM_ANDAMENTO" : "EM_ANDAMENTO:B";
  }

  private ErroApi recusar(Recusa recusa, Retrato atual, Assento quem, Instant agora) {
    return ErroApi.comVisao(
        Codigo.de(recusa), detalhe(recusa, atual, quem), visao(atual, quem, agora));
  }

  private static String detalhe(Recusa recusa, Retrato atual, Assento quem) {
    return switch (recusa) {
      case LUGAR_OCUPADO ->
          atual
              .participante(quem.parceiro())
              .map(p -> p.apelido().valor() + " acabou de usar este lugar.")
              .orElse("Este lugar já está ocupado.");
      case PECA_ALHEIA -> "Esta peça não é sua.";
      case LUGAR_INVALIDO -> "Esta peça não vai nesse lugar.";
      case VERSAO_OBSOLETA -> "O terraço mudou enquanto você decidia.";
      case ESPERE_PRIMEIRA_PECA -> "Espere a outra pessoa colocar a primeira peça.";
      case FASE_INVALIDA -> "Isso não pode ser feito agora.";
      case INCOMPLETA -> "A composição ainda não está completa.";
      case ABERTURA_EM_ANDAMENTO -> "Espere as lanternas acenderem.";
    };
  }

  /**
   * Retrato com a abertura concluída pelo tempo, se chegou ao máximo. Avançar não é ação: não
   * renova a expiração. Chamar com o lock.
   */
  private Retrato comAberturaAvancada(Retrato atual, Instant agora) {
    Estado avancado = Regras.avancarAbertura(cenario, atual.estado(), agora);
    return avancado == atual.estado() ? atual : atual.comEstado(avancado);
  }

  /** Retrato com a expiração aplicada. Chamar com o lock. */
  private Retrato retratoVigente(Instant agora) {
    Retrato atual = retrato;
    if (deContas()) {
      if (atual.encerramento().isPresent() || faseNativa instanceof Encerrado) {
        return atual;
      }
      RetratoDoEncontro antes = retratoDoEncontro(atual);
      RetratoDoEncontro depois =
          vencerSePreciso(
              tipo == Tipo.PRIVADA
                  ? RepositorioDeEncontros.Origem.PRIVADO
                  : RepositorioDeEncontros.Origem.PUBLICO,
              antes,
              agora,
              limitesDoEncontro,
              limites,
              terminaEm);
      if (depois.fase() instanceof Encerrado fim) {
        return encerrarInterno(atual, fim, sqlMotivo(fim.motivo()), Optional.empty(), false, false);
      }
      if (!depois.equals(antes)) {
        this.faseNativa = depois.fase();
      }
      return atual;
    }
    Instant reserva = ocupaVagaDesde;
    if (atual.encerramento().isEmpty()
        && tipo == Tipo.PRIVADA
        && reservado != null
        && reserva != null
        && !reivindicados.contains(Assento.B)
        && agora.isAfter(reserva.plus(limites.prazoParaEntrar()))) {
      atual =
          atual.encerrado(MotivoEncerramento.CANCELADA, reserva.plus(limites.prazoParaEntrar()));
      retrato = atual;
      LOG.info("Encontro {} encerrada: {}", id, MotivoEncerramento.CANCELADA);
    }
    if (atual.encerramento().isEmpty() && !agora.isBefore(atual.expiraEm(limites))) {
      atual = atual.encerrado(MotivoEncerramento.EXPIROU, atual.expiraEm(limites));
      retrato = atual;
      LOG.info("Encontro {} encerrada: {}", id, MotivoEncerramento.EXPIROU);
    }
    return atual;
  }

  /** Retrato vigente de sala aberta; lápide vira 410 e lápide vencida, 404. Chamar com o lock. */
  private Retrato exigirAberta(Instant agora) {
    Retrato atual = retratoVigente(agora);
    Optional<Encerramento> encerramento = atual.encerramento();
    if (encerramento.isEmpty()) {
      return atual;
    }
    if (!agora.isBefore(encerramento.get().em().plus(limites.lapide()))) {
      throw new ErroApi(Codigo.SALA_INEXISTENTE, "Este terraço não existe mais.");
    }
    throw ErroApi.encerrada(encerramento.get().motivo());
  }

  private static Estado aceitoOuFalha(Decisao decisao) {
    return switch (decisao) {
      case Decisao.Aceita(Estado estado) -> estado;
      case Decisao.Recusada(Recusa recusa) ->
          throw new IllegalStateException("Regra recusou entrada já validada: " + recusa);
    };
  }
}
