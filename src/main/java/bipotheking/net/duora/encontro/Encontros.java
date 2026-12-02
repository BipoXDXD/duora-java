package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.RepositorioDeSalas.Registro;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.game.Lugar;
import bipotheking.net.duora.game.Peca;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.sala.CodigoSala;
import bipotheking.net.duora.web.CodigoWeb;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Fachada transacional. O PostgreSQL é a única autoridade; modelos vivem só nesta operação. */
@Component
class Encontros {
  private static final Logger LOG = LoggerFactory.getLogger(Encontros.class);
  private final RepositorioDeSalas repositorio;
  private final TempoDasSalas tempo;
  private final LimitesSala limites;
  private final CatalogoDeCenarios catalogo;
  private final TransactionTemplate transacao;

  Encontros(
      RepositorioDeSalas repositorio,
      TempoDasSalas tempo,
      LimitesSala limites,
      CatalogoDeCenarios catalogo,
      TransactionTemplate transacao) {
    this.repositorio = repositorio;
    this.tempo = tempo;
    this.limites = limites;
    this.catalogo = catalogo;
    this.transacao = transacao;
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
      Participante criador = new Participante(Assento.A, apelidoA, resumoDescartado(), a);
      Participante reservado = new Participante(Assento.B, apelidoB, resumoDescartado(), b);
      Encontro sala =
          Encontro.pareada(
              Segredos.novoIdDeSala(), criador, reservado, cenario, relogio(agora), limites);
      repositorio.gravar(sala.registro());
      registrarCriacao(sala.id(), "PAREADA");
      return sala.id();
    });
  }

  Privada criarPrivada(ContaId conta, Apelido apelido, Cenario cenario) {
    return executar(agora -> {
      varrer(agora);
      exigirSemEncontro(conta, agora);
      prepararCota(true, agora);
      Convite convite = Convite.novo();
      Participante a = new Participante(Assento.A, apelido, resumoDescartado(), conta);
      Encontro sala =
          Encontro.privada(Segredos.novoIdDeSala(), a, convite, cenario, relogio(agora), limites);
      repositorio.gravar(sala.registro());
      registrarCriacao(sala.id(), "PRIVADA");
      return new Privada(sala.id(), convite);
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
      Registro registro =
          repositorio
              .porConvite("PRIVADA", Segredos.resumo(convite))
              .orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
      exigirSemEncontro(convidado, agora);
      return transformar(
          registro,
          agora,
          sala -> {
            ContaId criador = sala.contaDoCriador().orElseThrow(CodigoSala.CONVITE_INVALIDO::erro);
            sala.receberConvidado(
                new Participante(Assento.B, apelido, resumoDescartado(), convidado));
            return new EntradaPrivada(sala.id(), criador, sala.cenario());
          });
    });
  }

  Optional<ContaId> criadorDoConvite(String convite) {
    Instant agora = tempo.agora();
    return repositorio
        .porConvite("PRIVADA", Segredos.resumo(convite))
        .filter(r -> r.encerradaEm() == null)
        .map(r -> restaurar(r, agora))
        .filter(Encontro::aguardandoConvidado)
        .flatMap(Encontro::contaDoCriador);
  }

  Entrada reivindicar(String salaId, ContaId conta) {
    return executar(agora -> {
      Registro registro =
          repositorio
              .porId(salaId)
              .filter(r -> r.deContas() && r.encerradaEm() == null)
              .orElseThrow(CodigoSala.ENCONTRO_INEXISTENTE::erro);
      String token = Segredos.novoToken(Segredos.BYTES_ASSENTO);
      Visao visao =
          transformar(
              registro, agora, sala -> sala.reivindicar(conta, Segredos.resumo(token)).visao());
      return new Entrada(token, visao);
    });
  }

  Visao consultar(Optional<String> token) {
    return comAssento(token, (sala, assento) -> sala.consultar(assento));
  }

  Optional<Visao> consultar(ContaId conta) {
    return executar(agora ->
        localizar(conta, agora)
            .map(registro ->
                transformar(
                    registro,
                    agora,
                    encontro -> encontro.consultar(encontro.entrarComConta(conta)))));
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
      localizar(conta, agora)
          .ifPresent(registro ->
              transformar(
                  registro,
                  agora,
                  encontro -> {
                    encontro.sair();
                    return null;
                  }));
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
    return repositorio.todas().stream()
        .filter(r -> r.deContas() && r.encerradaEm() == null)
        .filter(r -> {
          Encontro sala = restaurar(r, agora);
          return sala.ativa() && sala.daConta(conta);
        })
        .map(Registro::id)
        .findFirst();
  }

  boolean presente(String id, ContaId conta) {
    Instant agora = tempo.agora();
    return repositorio
        .porId(id)
        .filter(r -> r.deContas() && r.encerradaEm() == null)
        .map(r -> restaurar(r, agora))
        .filter(Encontro::ativa)
        .map(s -> s.presente(conta))
        .orElse(false);
  }

  boolean encontroAtivo(String id) {
    Instant agora = tempo.agora();
    return repositorio
        .porId(id)
        .filter(r -> r.deContas() && r.encerradaEm() == null)
        .map(r -> restaurar(r, agora))
        .map(Encontro::ativa)
        .orElse(false);
  }

  List<Instant> inicioDasVagas() {
    Instant agora = tempo.agora();
    return repositorio.todas().stream()
        .filter(r -> r.deContas() && r.encerradaEm() == null)
        .map(r -> restaurar(r, agora))
        .filter(Encontro::ativa)
        .flatMap(sala -> sala.ocupaVagaDesde().stream())
        .toList();
  }

  void cancelarDaContaExcluida(ContaId conta) {
    executar(agora -> {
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
    return repositorio.todas().size();
  }

  void varrer() {
    executar(agora -> {
      varrer(agora);
      return null;
    });
  }

  private void varrer(Instant agora) {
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

  private void prepararCota(boolean deContas, Instant agora) {
    varrer(agora);
    List<Registro> tipo =
        repositorio.todas().stream().filter(r -> r.deContas() == deContas).toList();
    if (tipo.size() >= limites.maximoTotal()) {
      tipo.stream()
          .filter(r -> r.encerradaEm() != null)
          .min(Comparator.comparing(Registro::encerradaEm))
          .ifPresent(r -> repositorio.remover(r.id()));
      tipo = repositorio.todas().stream().filter(r -> r.deContas() == deContas).toList();
    }
    if (tipo.size() >= limites.maximoTotal()
        || (!deContas
            && tipo.stream().filter(r -> r.encerradaEm() == null).count()
                >= limites.maximoSalas())) {
      throw new ErroApi(Codigo.LIMITE_SALAS, "Há terraços demais abertos agora. Tente mais tarde.");
    }
  }

  private void exigirSemEncontro(ContaId conta, Instant agora) {
    if (salaAtivaDe(conta, agora).isPresent()) {
      throw CodigoSala.JA_EM_ENCONTRO.erro();
    }
  }

  private Visao comAssento(Optional<String> token, BiFunction<Encontro, Assento, Visao> acao) {
    return comAssento(token, cenario -> acao);
  }

  private Visao comConta(
      ContaId conta, Function<Cenario, BiFunction<Encontro, Assento, Visao>> preparar) {
    return executar(agora -> {
      Registro registro =
          localizar(conta, agora).orElseThrow(CodigoEncontro.FORA_DE_ENCONTRO::erro);
      Cenario cenario = catalogo.porId(registro.cenario()).orElseThrow();
      BiFunction<Encontro, Assento, Visao> acao = preparar.apply(cenario);
      return transformar(
          registro, agora, encontro -> acao.apply(encontro, encontro.entrarComConta(conta)));
    });
  }

  private Optional<Registro> localizar(ContaId conta, Instant agora) {
    return repositorio.todas().stream()
        .filter(registro -> registro.deContas() && registro.encerradaEm() == null)
        .filter(registro -> {
          Encontro encontro = restaurar(registro, agora);
          if (!encontro.daConta(conta)) {
            return false;
          }
          if (!encontro.ativa()) {
            // A consulta vazia também publica a expiração, redigindo o estado e as reservas.
            repositorio.gravar(encontro.registro());
            return false;
          }
          return true;
        })
        .findFirst();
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

  private static String resumoDescartado() {
    return Segredos.resumo(Segredos.novoToken(Segredos.BYTES_ASSENTO));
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
