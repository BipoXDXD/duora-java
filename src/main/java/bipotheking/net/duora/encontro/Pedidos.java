package bipotheking.net.duora.encontro;

import org.jspecify.annotations.Nullable;

/** Corpos aceitos pela API. Campos desconhecidos são recusados pelo Jackson. */
final class Pedidos {

  private Pedidos() {}

  record CriarSala(@Nullable String apelido, @Nullable String cenario) {}

  record Entrar(@Nullable String convite, @Nullable String apelido) {
    @Override
    public String toString() {
      return "Entrar[convite=***]";
    }
  }

  record Colocar(@Nullable String peca, @Nullable String lugar, @Nullable Long versaoEsperada) {}

  record Sinalizar(@Nullable String peca, @Nullable String lugar) {}

  record Pronto(@Nullable Long versao, @Nullable Boolean pronto) {}

  record RespostaDeEncerramento(@Nullable Boolean aceito) {}

  record ConsentimentoDeImagens(@Nullable Boolean aceito) {}
}
