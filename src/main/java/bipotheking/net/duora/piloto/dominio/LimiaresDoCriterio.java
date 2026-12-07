package bipotheking.net.duora.piloto.dominio;

/** Limiares de amostra mínima, sucesso e guarda-corpos do critério do piloto. */
public record LimiaresDoCriterio(
    int semanas,
    int encontrosMinimos,
    int respostasMinimas,
    double desejo,
    double retorno,
    double denunciasMaximo,
    double slaMinimo) {

  public LimiaresDoCriterio {
    if (semanas < 0 || encontrosMinimos < 0 || respostasMinimas < 0) {
      throw new IllegalArgumentException("Limiares de amostra não podem ser negativos.");
    }
    proporcao(desejo, "desejo");
    proporcao(retorno, "retorno");
    proporcao(denunciasMaximo, "denunciasMaximo");
    proporcao(slaMinimo, "slaMinimo");
  }

  public static LimiaresDoCriterio padrao() {
    return new LimiaresDoCriterio(4, 40, 30, 0.60, 0.30, 0.05, 0.90);
  }

  private static void proporcao(double valor, String nome) {
    if (Double.isNaN(valor) || valor < 0.0 || valor > 1.0) {
      throw new IllegalArgumentException(nome + " deve estar entre 0 e 1: " + valor);
    }
  }
}
