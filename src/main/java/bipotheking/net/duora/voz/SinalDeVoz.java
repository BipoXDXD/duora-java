package bipotheking.net.duora.voz;

import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;

/**
 * União exclusiva de sinalização WebRTC de voz: descrição SDP ({@code offer}/{@code answer}) com
 * exatamente uma seção {@code audio}, ou candidato ICE (podendo ser {@code null} no fim dos
 * candidatos).
 */
public sealed interface SinalDeVoz permits SinalDeVoz.Descricao, SinalDeVoz.Candidato {

  int MAX_SDP_BYTES = 16_384;
  int MAX_CANDIDATO_BYTES = 1_024;
  int MAX_TEXTO_CANDIDATO = 256;

  record Descricao(String type, String sdp) implements SinalDeVoz {

    public Descricao {
      if (!"offer".equals(type) && !"answer".equals(type)) {
        throw CodigoVoz.SDP_INVALIDO.erro();
      }
      if (sdp == null
          || sdp.isBlank()
          || sdp.getBytes(StandardCharsets.UTF_8).length > MAX_SDP_BYTES) {
        throw CodigoVoz.SDP_INVALIDO.erro();
      }
      validarSdpAudio(sdp);
    }

    private static void validarSdpAudio(String sdp) {
      String[] linhas = sdp.split("\\r?\\n", -1);
      int secoesMidia = 0;
      boolean temAudio = false;
      for (String linha : linhas) {
        for (int i = 0; i < linha.length(); i++) {
          char c = linha.charAt(i);
          if (c == '\0' || (c < ' ' && c != '\t')) {
            throw CodigoVoz.SDP_INVALIDO.erro();
          }
        }
        if (linha.startsWith("m=")) {
          secoesMidia++;
          if (linha.startsWith("m=audio ")) {
            temAudio = true;
          } else {
            throw CodigoVoz.SDP_INVALIDO.erro();
          }
        }
      }
      if (secoesMidia != 1 || !temAudio) {
        throw CodigoVoz.SDP_INVALIDO.erro();
      }
    }

    @Override
    public String toString() {
      return "Descricao[type=" + type + ", sdp=***]";
    }
  }

  record Candidato(@Nullable CandidatoIce candidato) implements SinalDeVoz {

    @Override
    public String toString() {
      return "Candidato[presente=" + (candidato != null) + "]";
    }
  }

  record CandidatoIce(
      String candidate,
      @Nullable String sdpMid,
      @Nullable Integer sdpMLineIndex,
      @Nullable String usernameFragment) {

    public CandidatoIce {
      if (candidate == null
          || candidate.getBytes(StandardCharsets.UTF_8).length > MAX_CANDIDATO_BYTES) {
        throw CodigoVoz.CANDIDATO_INVALIDO.erro();
      }
      if (sdpMid != null && sdpMid.getBytes(StandardCharsets.UTF_8).length > MAX_TEXTO_CANDIDATO) {
        throw CodigoVoz.CANDIDATO_INVALIDO.erro();
      }
      if (sdpMLineIndex != null && sdpMLineIndex < 0) {
        throw CodigoVoz.CANDIDATO_INVALIDO.erro();
      }
      if (usernameFragment != null
          && usernameFragment.getBytes(StandardCharsets.UTF_8).length > MAX_TEXTO_CANDIDATO) {
        throw CodigoVoz.CANDIDATO_INVALIDO.erro();
      }
    }

    @Override
    public String toString() {
      return "CandidatoIce[sdpMid=" + sdpMid + ", sdpMLineIndex=" + sdpMLineIndex + "]";
    }
  }
}
