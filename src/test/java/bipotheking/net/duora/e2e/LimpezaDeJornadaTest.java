package bipotheking.net.duora.e2e;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class LimpezaDeJornadaTest {
  @Test
  void tentaTodosOsObservadoresESaidasEPreservaAPrimeiraFalha() {
    List<String> tentadas = new ArrayList<>();
    AssertionError primeira = new AssertionError("observação");
    IllegalStateException segunda = new IllegalStateException("saída");
    Throwable obtida =
        assertThrows(
            Throwable.class,
            () ->
                LimpezaDeJornada.executar(
                    List.of(
                        () -> {
                          tentadas.add("observadorA");
                          throw primeira;
                        },
                        () -> tentadas.add("observadorB"),
                        () -> {
                          tentadas.add("saídaA");
                          throw segunda;
                        },
                        () -> tentadas.add("saídaB"))));

    assertSame(primeira, obtida);
    assertEquals(List.of("observadorA", "observadorB", "saídaA", "saídaB"), tentadas);
    assertArrayEquals(new Throwable[] {segunda}, obtida.getSuppressed());
  }

  @Test
  void mesmaFalhaEmDuasEtapasNaoSeAutossuprimeNemInterrompeASaida() {
    AssertionError primeira = new AssertionError("conexão encerrada");
    List<String> tentadas = new ArrayList<>();
    Throwable obtida =
        assertThrows(
            Throwable.class,
            () ->
                LimpezaDeJornada.executar(
                    List.of(
                        () -> {
                          tentadas.add("A");
                          throw primeira;
                        },
                        () -> {
                          tentadas.add("B");
                          throw primeira;
                        },
                        () -> tentadas.add("saída"))));
    assertSame(primeira, obtida);
    assertEquals(List.of("A", "B", "saída"), tentadas);
    assertArrayEquals(new Throwable[0], obtida.getSuppressed());
  }

  @Test
  void semFalhasExecutaTodasAsEtapasNaOrdem() throws Throwable {
    List<String> tentadas = new ArrayList<>();
    LimpezaDeJornada.executar(
        List.of(() -> tentadas.add("observação"), () -> tentadas.add("saída")));
    assertEquals(List.of("observação", "saída"), tentadas);
  }
}
