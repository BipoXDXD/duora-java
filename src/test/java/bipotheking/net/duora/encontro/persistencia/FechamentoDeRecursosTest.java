package bipotheking.net.duora.encontro.persistencia;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class FechamentoDeRecursosTest {
  @Test
  void semFalhaTentaTodosEmOrdem() {
    var fechados = new ArrayList<String>();
    assertThatCode(() ->
            FechamentoDeRecursos.fechar(
                () -> fechados.add("b"), () -> fechados.add("a"), () -> fechados.add("container")))
        .doesNotThrowAnyException();
    assertThat(fechados).containsExactly("b", "a", "container");
  }

  @Test
  void primeiraFalhaPermaneceEAsDemaisSaoSuprimidas() {
    var primeira = new IllegalStateException("primeira");
    var segunda = new IllegalArgumentException("segunda");
    var fechados = new ArrayList<String>();
    Throwable resultado =
        catchThrowable(() ->
            FechamentoDeRecursos.fechar(
                () -> {
                  fechados.add("b");
                  throw primeira;
                },
                () -> {
                  fechados.add("a");
                  throw segunda;
                },
                () -> fechados.add("container")));
    assertThat(fechados).containsExactly("b", "a", "container");
    assertThat(resultado).isSameAs(primeira);
    assertThat(resultado.getSuppressed()).containsExactly(segunda);
  }

  @Test
  void falhaDeInicializacaoPermaneceETodosOsRecursosSaoTentados() {
    var inicial = new IllegalStateException("inicial");
    var contexto = new IllegalArgumentException("contexto");
    var pool = new AssertionError("pool");
    var fechados = new ArrayList<String>();
    assertThatCode(() ->
            FechamentoDeRecursos.aposFalha(
                inicial,
                () -> {
                  fechados.add("contexto");
                  throw contexto;
                },
                () -> {
                  fechados.add("pool");
                  throw pool;
                }))
        .doesNotThrowAnyException();
    assertThat(fechados).containsExactly("contexto", "pool");
    assertThat(inicial.getSuppressed()).containsExactly(contexto, pool);
  }

  @Test
  void errorTambemPermanecePrimeiroSemImpedirOFechamentoSeguinte() {
    var erro = new AssertionError("primeiro");
    var ultima = new IllegalStateException("ultima");
    Throwable resultado =
        catchThrowable(() ->
            FechamentoDeRecursos.fechar(
                () -> {
                  throw erro;
                },
                () -> {
                  throw ultima;
                }));
    assertThat(resultado).isSameAs(erro);
    assertThat(resultado.getSuppressed()).containsExactly(ultima);
  }

  @Test
  void mesmaFalhaNaoGeraAutoSupressaoNemImpedeOsDemais() {
    var original = new IllegalStateException("mesma");
    var fechados = new ArrayList<String>();
    assertThatCode(() ->
            FechamentoDeRecursos.aposFalha(
                original,
                () -> {
                  throw original;
                },
                () -> fechados.add("pool")))
        .doesNotThrowAnyException();
    assertThat(original.getSuppressed()).isEmpty();
    assertThat(fechados).containsExactly("pool");
  }
}
