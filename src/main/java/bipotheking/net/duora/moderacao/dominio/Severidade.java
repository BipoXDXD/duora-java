package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.moderacao.MotivoDenuncia;
import java.util.Objects;

/** Severidade objetiva de análise na fila de moderação, derivada do motivo e da origem. */
public enum Severidade {
  P0,
  P1,
  P2;

  public static Severidade de(MotivoDenuncia motivo, OrigemDenuncia origem) {
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(origem, "origem");
    if (motivo == MotivoDenuncia.PARECE_MENOR) {
      return P0;
    }
    if (origem == OrigemDenuncia.TRIAGEM) {
      return P1;
    }
    return switch (motivo) {
      case PARECE_MENOR -> P0;
      case IMAGEM_SENSIVEL, ASSEDIO -> P1;
      case SPAM_OU_GOLPE, OUTRO -> P2;
    };
  }

  public static Severidade daDenunciaPublica(String motivo) {
    Objects.requireNonNull(motivo, "motivo");
    return switch (motivo) {
      case "PARECE_MENOR", "ABUSO_INFANTIL" -> P0;
      case "IMAGEM_INTIMA", "ASSEDIO" -> P1;
      case "GOLPE", "OUTRO" -> P2;
      default ->
          throw new IllegalArgumentException("Motivo de denúncia pública desconhecido: " + motivo);
    };
  }
}
