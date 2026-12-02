package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import java.util.Objects;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Guarda e sessão ficam na mesma transação do estado lido ou alterado, nesta ordem. */
@Component
class AcessoAoEncontro {
  private record Resposta<T>(@Nullable T valor, @Nullable ErroApi recusa) {}

  private final RepositorioDeSalas repositorio;
  private final Sessoes sessoes;
  private final TransactionTemplate transacao;

  AcessoAoEncontro(RepositorioDeSalas repositorio, Sessoes sessoes, TransactionTemplate transacao) {
    this.repositorio = repositorio;
    this.sessoes = sessoes;
    this.transacao = transacao;
  }

  <T> T executar(SessaoAtiva sessao, Supplier<T> acao) {
    Resposta<T> resposta =
        Objects.requireNonNull(
            transacao.execute(status -> {
              repositorio.travarEstado();
              sessoes.conferir(sessao);
              try {
                return new Resposta<>(acao.get(), null);
              } catch (ErroApi recusa) {
                // A fachada conserva presença e avanços temporais até quando uma regra recusa a
                // jogada.
                return new Resposta<T>(null, recusa);
              }
            }));
    if (resposta.recusa() != null) {
      throw resposta.recusa();
    }
    return resposta.valor();
  }
}
