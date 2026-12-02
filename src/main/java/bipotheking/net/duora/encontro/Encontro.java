package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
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
import bipotheking.net.duora.sala.CodigoSala;
import java.time.Clock;
import java.time.Duration;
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

    void encerrar(RetratoGravado novo, Encerramento fim);
  }

  private final String id;
  private final String resumoConvite;
  private final Cenario cenario;
  private final Clock relogio;
  private final LimitesSala limites;
  private final Instant abertaEm;
  private final Tipo tipo;
  private final @Nullable Instant terminaEm;
  private final Duration duracaoConvite;
  private final @Nullable Persistidor persistidor;
  private final Map<ContaId, Optional<FotoId>> fotosEleitas;
  private final Optional<RetratoGravado.PedidoDeEncerrarGravado> pedidoDeEncerrar;
  private final Set<Assento> consentimentoDeImagens;
  private @Nullable String ultimaFasePersistida;
  private @Nullable Estado ultimoEstadoPersistido;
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
    this.abertaEm = relogio.instant();
    this.tipo = tipo;
    this.terminaEm = null;
    this.duracaoConvite = LimitesDoEncontro.PADRAO.conviteSemConvidado();
    this.persistidor = null;
    this.fotosEleitas = Map.of();
    this.pedidoDeEncerrar = Optional.empty();
    this.consentimentoDeImagens = Set.of();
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
    this.abertaEm = registro.abertaEm();
    this.tipo = Tipo.valueOf(registro.tipo());
    this.terminaEm = null;
    this.duracaoConvite = LimitesDoEncontro.PADRAO.conviteSemConvidado();
    this.persistidor = null;
    this.fotosEleitas = Map.of();
    this.pedidoDeEncerrar = Optional.empty();
    this.consentimentoDeImagens = Set.of();
    this.reservado = conteudo.reservado() == null ? null : participante(conteudo.reservado());
    this.ocupaVagaDesde = registro.ocupaVagaDesde();
    this.reivindicados.addAll(conteudo.reivindicados());
    Map<Assento, Participante> participantes = new EnumMap<>(Assento.class);
    conteudo
        .participantes()
        .forEach((assento, pessoa) -> participantes.put(assento, participante(pessoa)));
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
    this.abertaEm = registro.abertoEm();
    this.tipo =
        registro.origem() == RepositorioDeEncontros.Origem.PUBLICO ? Tipo.PAREADA : Tipo.PRIVADA;
    this.terminaEm = registro.terminaEm().orElse(null);
    this.duracaoConvite = limitesDoEncontro.conviteSemConvidado();
    this.persistidor = persistidor;
    RetratoGravado gravado = registro.retrato();
    Map<ContaId, Optional<FotoId>> fotos = new HashMap<>();
    gravado.participantes().values().forEach(p -> fotos.put(p.conta(), p.fotoEleita()));
    this.fotosEleitas = Map.copyOf(fotos);
    this.pedidoDeEncerrar = gravado.pedidoDeEncerrar();
    this.consentimentoDeImagens = gravado.consentimentoDeImagens();
    this.ultimaFasePersistida = gravado.faseDoEncontro();
    this.ultimoEstadoPersistido = gravado.jogo();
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
                    MotivoEncerramento.valueOf(registro.motivo().orElse("TEMPO_ESGOTADO")), em));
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
      retrato = atual;
    } finally {
      trava.unlock();
    }
    return Optional.of(
        Visao.de(cenario, atual, resumoConvite, assento, agora, limites, encontroId()));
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
      publicar(atual, primeiraChegada || precisavaPersistir(atual));
    } finally {
      trava.unlock();
    }
    LOG.info("Encontro {}: assento {} reivindicado", id, assento);
    return new Reivindicacao(
        anterior, Visao.de(cenario, atual, resumoConvite, assento, agora, limites, encontroId()));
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

  /** Encerra a sala para as duas pessoas. Sair de sala já encerrada não muda nada. */
  void sair() {
    encerrar(MotivoEncerramento.SAIU);
  }

  /** Encerra sem jogo (ninguém chegou no prazo). Cancelar sala já encerrada não muda nada. */
  void cancelar() {
    encerrar(MotivoEncerramento.CANCELADA);
  }

  void encerrar(MotivoEncerramento motivo) {
    trava.lock();
    try {
      Instant agora = relogio.instant();
      Retrato atual = retratoVigente(agora);
      if (atual.encerramento().isEmpty()) {
        encerrarInterno(atual, motivo, agora);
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
        encerrarInterno(atual, MotivoEncerramento.CONTA_EXCLUIDA, agora);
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
    Instant agora;
    Retrato atual;
    trava.lock();
    try {
      agora = relogio.instant();
      Retrato base = comAberturaAvancada(exigirAberta(agora), agora).comContato(quem, agora);
      switch (regra.apply(base.estado(), agora)) {
        case Decisao.Aceita(Estado novo) -> {
          atual = comAberturaAvancada(base.comAcao(novo, agora), agora);
          publicar(atual, precisavaPersistir(atual));
        }
        case Decisao.Recusada(Recusa recusa) -> {
          if (!deContas()) {
            retrato = base;
          }
          throw recusar(recusa, base, quem, agora);
        }
      }
    } finally {
      trava.unlock();
    }
    return Visao.de(cenario, atual, resumoConvite, quem, agora, limites, encontroId());
  }

  private void publicar(Retrato novo, boolean gravar) {
    if (gravar && persistidor != null) {
      RetratoGravado gravado = retratoGravado(novo);
      persistidor.salvar(gravado);
      this.ultimaFasePersistida = gravado.faseDoEncontro();
      this.ultimoEstadoPersistido = gravado.jogo();
    }
    this.retrato = novo;
  }

  private boolean precisavaPersistir(Retrato novo) {
    if (persistidor == null) {
      return false;
    }
    String novaFase = faseDoEncontro(novo);
    return !novaFase.equals(ultimaFasePersistida) || !novo.estado().equals(ultimoEstadoPersistido);
  }

  private Retrato encerrarInterno(Retrato atual, MotivoEncerramento motivo, Instant em) {
    Retrato fechado = atual.encerrado(motivo, em);
    if (persistidor != null) {
      persistidor.encerrar(retratoGravado(fechado), fechado.encerramento().orElseThrow());
      this.ultimaFasePersistida = "ENCERRADO";
    }
    this.retrato = fechado;
    LOG.info("Encontro {} encerrada: {}", id, motivo);
    return fechado;
  }

  private RetratoGravado retratoGravado(Retrato r) {
    Map<Assento, RetratoGravado.ParticipanteGravado> participantes = new EnumMap<>(Assento.class);
    r.participantes().forEach((assento, p) -> participantes.put(assento, participanteGravado(p)));
    Participante vaga = reservado;
    if (vaga != null && !participantes.containsKey(vaga.assento())) {
      participantes.put(vaga.assento(), participanteGravado(vaga));
    }
    return new RetratoGravado(
        faseDoEncontro(r), r.estado(), participantes, pedidoDeEncerrar, consentimentoDeImagens);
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
        Codigo.de(recusa),
        detalhe(recusa, atual, quem),
        Visao.de(cenario, atual, resumoConvite, quem, agora, limites, encontroId()));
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
      if (atual.encerramento().isPresent()) {
        return atual;
      }
      if (tipo == Tipo.PRIVADA && reservado == null && atual.participante(Assento.B).isEmpty()) {
        Instant expiraConvite = abertaEm.plus(duracaoConvite);
        if (!agora.isBefore(expiraConvite)) {
          return encerrarInterno(atual, MotivoEncerramento.CONVITE_EXPIROU, expiraConvite);
        }
        return atual;
      }
      Instant reserva = ocupaVagaDesde;
      if (tipo == Tipo.PRIVADA
          && reservado != null
          && reserva != null
          && !reivindicados.contains(Assento.B)
          && agora.isAfter(reserva.plus(limites.prazoParaEntrar()))) {
        return encerrarInterno(
            atual, MotivoEncerramento.CANCELADA, reserva.plus(limites.prazoParaEntrar()));
      }
      if (terminaEm != null && !agora.isBefore(terminaEm)) {
        return encerrarInterno(atual, MotivoEncerramento.TEMPO_ESGOTADO, terminaEm);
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
