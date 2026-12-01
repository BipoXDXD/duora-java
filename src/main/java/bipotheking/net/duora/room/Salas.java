package bipotheking.net.duora.room;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.sala.CodigoSala;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Registro das salas em memória, indexado pelo resumo SHA-256 dos tokens de assento e de convite.
 * Os convites privados (entre contas) têm um índice próprio, separado do terraço anônimo: um
 * convite de um não abre a sala do outro.
 */
@Component
class Salas {

  private static final Logger LOG = LoggerFactory.getLogger(Salas.class);

  private final Clock relogio;
  private final LimitesSala limites;
  private final Set<Sala> todas = ConcurrentHashMap.newKeySet();
  private final Map<String, Sala> porAssento = new ConcurrentHashMap<>();
  private final Map<String, Sala> porConvite = new ConcurrentHashMap<>();
  private final Map<String, Sala> porConvitePrivado = new ConcurrentHashMap<>();

  Salas(Clock relogio, LimitesSala limites) {
    this.relogio = relogio;
    this.limites = limites;
  }

  /** Pessoa já sentada numa sala, identificada pelo cookie. */
  record Assentado(Sala sala, Assento assento) {}

  /** A sala privada recém-criada e o convite dela, que só quem criou recebe. */
  record Privada(String id, Convite convite) {}

  /** Quem entrou pelo convite privado: a sala e a conta que a criou. */
  record EntradaPrivada(String id, ContaId criador, Cenario cenario) {}

  /** Resultado de criar ou entrar: o token vai só para o cookie. */
  record Entrada(String token, Visao visao) {
    @Override
    public String toString() {
      return "Entrada[token=***]";
    }
  }

  /**
   * Cria a sala de A no cenário dado. Sincronizado para que a contagem e o registro sejam um passo
   * só. No teto de memória, a lápide mais antiga é descartada para abrir espaço.
   */
  synchronized Entrada criar(Apelido apelido, Cenario cenario) {
    if (total(false) >= limites.maximoTotal()) {
      descartarLapideMaisAntiga(false);
    }
    long ativas = todas.stream().filter(sala -> !sala.deContas() && sala.ativa()).count();
    if (ativas >= limites.maximoSalas() || total(false) >= limites.maximoTotal()) {
      throw new ErroApi(Codigo.LIMITE_SALAS, "Há terraços demais abertos agora. Tente mais tarde.");
    }
    String token = Segredos.novoToken(Segredos.BYTES_ASSENTO);
    Convite convite = Convite.novo();
    Participante criador = Participante.anonimo(Assento.A, apelido, Segredos.resumo(token));
    Sala sala = new Sala(Segredos.novoIdDeSala(), criador, convite, cenario, relogio, limites);
    todas.add(sala);
    porAssento.put(criador.resumoToken(), sala);
    porConvite.put(convite.resumo(), sala);
    LOG.info("Sala {} criada ({} ativas, {} no total)", sala.id(), ativas + 1, todas.size());
    return new Entrada(token, sala.consultar(Assento.A));
  }

  /**
   * Cria a sala de duas contas: A criadora, B reservado, os dois com tokens descartados até
   * reivindicarem. Conta só no teto de memória, não nas vagas do terraço anônimo, e fica fora do
   * índice de convites.
   */
  synchronized String criarPareada(
      ContaId a, Apelido apelidoA, ContaId b, Apelido apelidoB, Cenario cenario) {
    exigirSemEncontro(a);
    exigirSemEncontro(b);
    if (total(true) >= limites.maximoTotal()) {
      descartarLapideMaisAntiga(true);
    }
    if (total(true) >= limites.maximoTotal()) {
      throw new ErroApi(Codigo.LIMITE_SALAS, "Há terraços demais abertos agora. Tente mais tarde.");
    }
    Participante criador = new Participante(Assento.A, apelidoA, resumoDescartado(), a);
    Participante reservado = new Participante(Assento.B, apelidoB, resumoDescartado(), b);
    Sala sala =
        Sala.pareada(Segredos.novoIdDeSala(), criador, reservado, cenario, relogio, limites);
    todas.add(sala);
    LOG.info("Sala {} pareada criada ({} no total)", sala.id(), todas.size());
    return sala.id();
  }

  /**
   * Cria a sala privada da conta: A com token descartado até reivindicar, B vago até alguém entrar
   * pelo convite. Como a pareada, conta só no teto de memória. A conta já em encontro é conferida
   * aqui, no mesmo passo da criação, para duas criações simultâneas não abrirem duas salas.
   *
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@code JA_EM_ENCONTRO}
   */
  synchronized Privada criarPrivada(ContaId criador, Apelido apelido, Cenario cenario) {
    exigirSemEncontro(criador);
    if (total(true) >= limites.maximoTotal()) {
      descartarLapideMaisAntiga(true);
    }
    if (total(true) >= limites.maximoTotal()) {
      throw new ErroApi(Codigo.LIMITE_SALAS, "Há terraços demais abertos agora. Tente mais tarde.");
    }
    Convite convite = Convite.novo();
    Participante dono = new Participante(Assento.A, apelido, resumoDescartado(), criador);
    Sala sala = Sala.privada(Segredos.novoIdDeSala(), dono, convite, cenario, relogio, limites);
    todas.add(sala);
    porConvitePrivado.put(convite.resumo(), sala);
    LOG.info("Sala {} privada criada ({} no total)", sala.id(), todas.size());
    return new Privada(sala.id(), convite);
  }

  /** Quem criou a sala do convite privado, enquanto ela espera o convidado. */
  Optional<ContaId> criadorDoConvite(String convite) {
    return Optional.ofNullable(porConvitePrivado.get(Segredos.resumo(convite)))
        .filter(Sala::aguardandoConvidado)
        .flatMap(Sala::contaDoCriador);
  }

  /**
   * Reserva B da sala do convite privado para a conta; o convite sai do índice (uso único).
   * Sincronizado para duas entradas com o mesmo convite não passarem as duas.
   *
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@code CONVITE_INVALIDO} se o convite não
   *     existe, já foi usado ou a sala encerrou; {@code JA_EM_ENCONTRO} se o convidado já está num
   *     encontro (conferido aqui, para duas entradas simultâneas não o porem em duas salas)
   */
  synchronized EntradaPrivada entrarPrivado(String convite, ContaId convidado, Apelido apelido) {
    Sala sala =
        Optional.ofNullable(porConvitePrivado.get(Segredos.resumo(convite)))
            .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
    exigirSemEncontro(convidado);
    ContaId criador = sala.contaDoCriador().orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
    sala.receberConvidado(new Participante(Assento.B, apelido, resumoDescartado(), convidado));
    porConvitePrivado.remove(sala.resumoConvite(), sala);
    return new EntradaPrivada(sala.id(), criador, sala.cenario());
  }

  /**
   * Desfaz a entrada do convidado na sala privada e põe o convite de volta no índice. Não faz nada
   * se o convidado já reivindicou o assento ou a sala encerrou.
   */
  synchronized void devolverConvite(String salaId, ContaId convidado) {
    porId(salaId)
        .filter(sala -> sala.devolverConvite(convidado))
        .ifPresent(sala -> porConvitePrivado.put(sala.resumoConvite(), sala));
  }

  private void exigirSemEncontro(ContaId conta) {
    if (salaAtivaDe(conta).isPresent()) {
      throw CodigoSala.JA_EM_ENCONTRO.erro();
    }
  }

  /**
   * Emite um token novo para o assento da conta; o anterior deixa de valer. Sincronizado para a
   * troca no índice acompanhar a ordem das trocas na sala.
   */
  synchronized Entrada reivindicar(String salaId, ContaId conta) {
    Sala sala = porId(salaId).orElseThrow(CodigoSala.ENCONTRO_INEXISTENTE::erro);
    String token = Segredos.novoToken(Segredos.BYTES_ASSENTO);
    String resumo = Segredos.resumo(token);
    Sala.Reivindicacao reivindicacao = sala.reivindicar(conta, resumo);
    reivindicacao.resumoAnterior().ifPresent(anterior -> porAssento.remove(anterior, sala));
    porAssento.put(resumo, sala);
    return new Entrada(token, reivindicacao.visao());
  }

  /**
   * A sala ligada a contas ativa da conta (pareada ou privada, com ou sem convidado), se houver.
   */
  Optional<String> salaAtivaDe(ContaId conta) {
    return encontrosAtivos().stream().filter(sala -> sala.daConta(conta)).map(Sala::id).findFirst();
  }

  /** Se a conta já reivindicou o assento dela na sala. */
  boolean presente(String salaId, ContaId conta) {
    return porId(salaId).map(sala -> sala.presente(conta)).orElse(false);
  }

  boolean encontroAtivo(String salaId) {
    return porId(salaId).filter(Sala::deContas).map(Sala::ativa).orElse(false);
  }

  synchronized void cancelarDaContaExcluida(ContaId conta) {
    todas.stream()
        .filter(sala -> sala.deContas() && sala.daConta(conta))
        .forEach(sala -> sala.encerrar(MotivoEncerramento.CONTA_EXCLUIDA));
  }

  /** Encerra a sala sem jogo; id desconhecido não muda nada. */
  void cancelar(String salaId) {
    porId(salaId).ifPresent(Sala::cancelar);
  }

  /** Salas ligadas a contas que ainda estão ativas, inclusive a privada à espera do convidado. */
  List<Sala> encontrosAtivos() {
    return todas.stream().filter(sala -> sala.deContas() && sala.ativa()).toList();
  }

  private Optional<Sala> porId(String salaId) {
    return todas.stream().filter(sala -> sala.id().equals(salaId)).findFirst();
  }

  private static String resumoDescartado() {
    return Segredos.resumo(Segredos.novoToken(Segredos.BYTES_ASSENTO));
  }

  /** O convite é de uso único: sai do índice assim que B entra. */
  Entrada entrar(String convite, Apelido apelido) {
    Sala sala =
        Optional.ofNullable(convite)
            .map(c -> porConvite.get(Segredos.resumo(c)))
            .orElseThrow(() -> new ErroApi(Codigo.CONVITE_INVALIDO, "Este convite não vale."));
    String token = Segredos.novoToken(Segredos.BYTES_ASSENTO);
    Participante parceiro = Participante.anonimo(Assento.B, apelido, Segredos.resumo(token));
    Visao visao = sala.entrar(parceiro);
    porConvite.remove(sala.resumoConvite(), sala);
    porAssento.put(parceiro.resumoToken(), sala);
    return new Entrada(token, visao);
  }

  Assentado localizar(Optional<String> token) {
    String resumo =
        Segredos.resumo(
            token.orElseThrow(
                () -> new ErroApi(Codigo.SEM_ASSENTO, "Entre num terraço para continuar.")));
    Sala sala = porAssento.get(resumo);
    Optional<Assento> assento = Optional.ofNullable(sala).flatMap(s -> s.assentoDe(resumo));
    if (assento.isEmpty()) {
      throw new ErroApi(Codigo.SALA_INEXISTENTE, "Este terraço não existe mais.");
    }
    return new Assentado(sala, assento.get());
  }

  /** Salas guardadas em memória: ativas e lápides. */
  int total() {
    return todas.size();
  }

  /** Esquece todas as salas. Existe para isolar os testes que dividem o mesmo contexto. */
  synchronized void esquecerTodas() {
    todas.clear();
    porAssento.clear();
    porConvite.clear();
    porConvitePrivado.clear();
  }

  /** Expira salas inativas e esquece lápides vencidas. */
  synchronized void varrer() {
    for (Sala sala : todas) {
      sala.expirarSeInativa();
      if (sala.descartavel()) {
        esquecer(sala);
      }
    }
  }

  private long total(boolean deContas) {
    return todas.stream().filter(sala -> sala.deContas() == deContas).count();
  }

  private void descartarLapideMaisAntiga(boolean deContas) {
    todas.forEach(Sala::expirarSeInativa);
    todas.stream()
        .filter(sala -> sala.deContas() == deContas && sala.encerradaEm().isPresent())
        .min(Comparator.comparing(sala -> sala.encerradaEm().orElseThrow()))
        .ifPresent(this::esquecer);
  }

  /** Remoção direta pelas chaves que a própria sala guarda. */
  private void esquecer(Sala sala) {
    todas.remove(sala);
    sala.resumosDeAssento().forEach(resumo -> porAssento.remove(resumo, sala));
    porConvite.remove(sala.resumoConvite(), sala);
    porConvitePrivado.remove(sala.resumoConvite(), sala);
    LOG.info("Sala {} removida", sala.id());
  }
}
