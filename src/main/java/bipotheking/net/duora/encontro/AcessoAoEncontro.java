package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.web.Idempotencia;
import java.util.Objects;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Guarda e sessão ficam na mesma transação do estado lido ou alterado, nesta ordem; conflito de
 * versão relê a visão vigente e falha de persistência responde 503 sem alterar estado.
 */
@Component
class AcessoAoEncontro {
  private static final Logger LOG = LoggerFactory.getLogger(AcessoAoEncontro.class);

  private record Resposta<T>(@Nullable T valor, @Nullable ErroApi recusa) {}

  private final RepositorioDeSalas repositorio;
  private final Sessoes sessoes;
  private final Encontros encontros;
  private final TransactionTemplate transacao;
  private final Idempotencia idempotencia;

  AcessoAoEncontro(
      RepositorioDeSalas repositorio,
      Sessoes sessoes,
      Encontros encontros,
      TransactionTemplate transacao,
      Idempotencia idempotencia) {
    this.repositorio = repositorio;
    this.sessoes = sessoes;
    this.encontros = encontros;
    this.transacao = transacao;
    this.idempotencia = idempotencia;
  }

  <T> T executar(SessaoAtiva sessao, Supplier<T> acao) {
    Resposta<T> resposta;
    try {
      resposta =
          Objects.requireNonNull(transacao.execute(status -> executarNaTransacao(sessao, acao)));
    } catch (ConflitoDePersistencia conflito) {
      throw conflitoComVisao(sessao);
    } catch (DataAccessException | TransactionException falha) {
      LOG.warn("Falha de persistência ao acessar encontro", falha);
      throw CodigoEncontro.INDISPONIVEL.erro();
    }
    if (resposta.recusa() != null) {
      throw resposta.recusa();
    }
    return resposta.valor();
  }

  <T> T executarComIdempotencia(
      SessaoAtiva sessao,
      @Nullable String chave,
      String escopo,
      String impressao,
      Class<T> tipo,
      Supplier<T> acao) {
    try {
      return idempotencia.executar(
          escopo,
          chave,
          impressao,
          tipo,
          () -> {
            repositorio.travarEstado();
            sessoes.conferir(sessao);
            return acao.get();
          });
    } catch (ConflitoDePersistencia conflito) {
      throw conflitoComVisao(sessao);
    } catch (DataAccessException | TransactionException falha) {
      LOG.warn("Falha de persistência ao acessar encontro", falha);
      throw CodigoEncontro.INDISPONIVEL.erro();
    }
  }

  private <T> Resposta<T> executarNaTransacao(SessaoAtiva sessao, Supplier<T> acao) {
    repositorio.travarEstado();
    sessoes.conferir(sessao);
    try {
      return new Resposta<>(acao.get(), null);
    } catch (ErroApi recusa) {
      // A fachada conserva avanços de domínio até quando uma regra recusa a jogada.
      return new Resposta<T>(null, recusa);
    }
  }

  private ErroApi conflitoComVisao(SessaoAtiva sessao) {
    Visao atual = relerVisao(sessao);
    if (atual != null) {
      return ErroApi.comVisao(
          Codigo.VERSAO_OBSOLETA, "O terraço mudou enquanto você decidia.", atual);
    }
    return new ErroApi(Codigo.VERSAO_OBSOLETA, "O terraço mudou enquanto você decidia.");
  }

  private @Nullable Visao relerVisao(SessaoAtiva sessao) {
    try {
      return encontros.visaoAtual(sessao.conta()).orElse(null);
    } catch (DataAccessException | TransactionException falha) {
      LOG.warn("Falha ao reler encontro após conflito de versão", falha);
      throw CodigoEncontro.INDISPONIVEL.erro();
    }
  }
}
