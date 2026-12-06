package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Textos neutros exibidos ao usuário para motivos de denúncia, suspensão e banimento. */
public final class TextosDeMotivo {

  private static final String IMAGEM_SENSIVEL =
      "Envio de imagem com nudez, sexo, violência explícita ou conteúdo chocante.";
  private static final String ASSEDIO = "Assédio ou ofensa a outra pessoa.";
  private static final String SPAM_OU_GOLPE = "Spam ou tentativa de golpe.";
  private static final String PARECE_MENOR = "Conta de pessoa com menos de 18 anos.";
  private static final String OUTRO = "Violação dos termos de uso.";
  private static final String FOTO_SENSIVEL = "Foto de perfil com conteúdo proibido.";

  private TextosDeMotivo() {}

  public static String para(MotivoDenuncia motivo) {
    Objects.requireNonNull(motivo, "motivo");
    return switch (motivo) {
      case IMAGEM_SENSIVEL -> IMAGEM_SENSIVEL;
      case ASSEDIO -> ASSEDIO;
      case SPAM_OU_GOLPE -> SPAM_OU_GOLPE;
      case PARECE_MENOR -> PARECE_MENOR;
      case OUTRO -> OUTRO;
    };
  }

  public static String para(MotivoBanimento motivo, @Nullable MotivoDenuncia motivoDenuncia) {
    Objects.requireNonNull(motivo, "motivo");
    return switch (motivo) {
      case FOTO_SENSIVEL -> FOTO_SENSIVEL;
      case DENUNCIA_CONFIRMADA -> motivoDenuncia != null ? para(motivoDenuncia) : OUTRO;
    };
  }

  public static String daRegra(MotivoBanimento motivo, @Nullable MotivoDenuncia motivoDenuncia) {
    return para(motivo, motivoDenuncia);
  }
}
