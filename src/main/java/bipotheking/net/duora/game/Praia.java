package bipotheking.net.duora.game;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** O Pôr do Sol Vermelho, o segundo cenário. */
public final class Praia {

  public static final String ID = "praia";

  public static final Zona CENTRO = new Zona("centro");
  public static final Zona LATERAL = new Zona("lateral");

  public static final Lugar C1 = new Lugar("C1", CENTRO);
  public static final Lugar C2 = new Lugar("C2", CENTRO);
  public static final Lugar L1 = new Lugar("L1", LATERAL);
  public static final Lugar L2 = new Lugar("L2", LATERAL);
  public static final Lugar R1 = new Lugar("R1", LATERAL);
  public static final Lugar R2 = new Lugar("R2", LATERAL);

  public static final Peca CADEIRA = new Peca("cadeira", Assento.A, CENTRO, true);
  public static final Peca GUARDA_SOL = new Peca("guarda-sol", Assento.A, LATERAL, false);
  public static final Peca VIOLAO = new Peca("violao", Assento.A, LATERAL, false);
  public static final Peca FOGUEIRA = new Peca("fogueira", Assento.B, CENTRO, true);
  public static final Peca CESTA = new Peca("cesta", Assento.B, LATERAL, false);
  public static final Peca TOCHA = new Peca("tocha", Assento.B, LATERAL, false);

  public static final Cenario CENARIO =
      new Cenario(
          ID,
          "O Pôr do Sol Vermelho",
          List.of(C1, C2, L1, L2, R1, R2),
          List.of(CADEIRA, GUARDA_SOL, VIOLAO, FOGUEIRA, CESTA, TOCHA),
          1,
          Duration.ofSeconds(20),
          2,
          Praia::desfecho,
          Optional.of(
              new DefinicaoDeAbertura(
                  "acender-junto", Duration.ofSeconds(5), Duration.ofSeconds(90))));

  private Praia() {}

  /** A secundária colocada de cada pessoa e o lado do mar para onde a cadeira fica virada. */
  private static Resultado desfecho(Composicao composicao, Cenario cenario) {
    Map<String, String> valores = new LinkedHashMap<>();
    valores.put("secundariaA", secundariaColocada(composicao, cenario, Assento.A).id());
    valores.put("secundariaB", secundariaColocada(composicao, cenario, Assento.B).id());
    boolean esquerdo = composicao.lugarDe(CADEIRA).orElseThrow().equals(C1);
    valores.put("ladoCadeira", esquerdo ? "esquerdo" : "direito");
    return new Resultado(valores);
  }

  private static Peca secundariaColocada(Composicao composicao, Cenario cenario, Assento dono) {
    return cenario.secundariasDe(dono).stream()
        .filter(composicao::colocada)
        .findFirst()
        .orElseThrow();
  }
}
