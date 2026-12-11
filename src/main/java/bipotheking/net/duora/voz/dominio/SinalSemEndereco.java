package bipotheking.net.duora.voz.dominio;

import bipotheking.net.duora.voz.SinalDeVoz;
import bipotheking.net.duora.voz.SinalDeVoz.Candidato;
import bipotheking.net.duora.voz.SinalDeVoz.CandidatoIce;
import bipotheking.net.duora.voz.SinalDeVoz.Descricao;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tira da sinalização o endereço de rede de quem fala. Só passa candidato {@code relay}, remontado
 * com o que é conhecido; o resto é descartado sem tentar adivinhar o formato.
 */
public final class SinalSemEndereco {

  private static final String PREFIXO_DO_CANDIDATO = "candidate:";

  /** {@code candidate:fundação componente transporte prioridade endereço porta typ tipo}. */
  private static final int CAMPOS_FIXOS = 8;

  private static final int POSICAO_DE_TYP = 6;
  private static final int POSICAO_DO_TIPO = 7;

  /** A origem do relay é o IP público de quem fala: vai sempre zerada. */
  private static final String ORIGEM_ZERADA = " raddr 0.0.0.0 rport 0";

  private static final Set<String> EXTENSOES_SEM_ENDERECO =
      Set.of("generation", "ufrag", "network-id", "network-cost", "tcptype");

  private static final String CONEXAO_ZERADA = "IN IP4 0.0.0.0";
  private static final Pattern LINHA = Pattern.compile("([^\\r\\n]*)(\\r?\\n|\\z)");
  private static final Pattern RTCP =
      Pattern.compile("a=rtcp:(?:(\\d+)(?=\\s|$))?(.*)", Pattern.CASE_INSENSITIVE);
  private static final String PORTA_SEM_USO = "9";

  private SinalSemEndereco() {}

  /** O sinal que pode ir para a outra pessoa; vazio quando não há o que publicar. */
  public static Optional<SinalDeVoz> limpar(SinalDeVoz sinal) {
    return switch (sinal) {
      case Descricao descricao ->
          Optional.of(new Descricao(descricao.type(), limparSdp(descricao.sdp())));
      case Candidato candidato -> limparCandidato(candidato);
    };
  }

  private static Optional<SinalDeVoz> limparCandidato(Candidato sinal) {
    CandidatoIce candidato = sinal.candidato();
    if (candidato == null || candidato.candidate().isEmpty()) {
      return Optional.of(sinal);
    }
    return relaySemOrigem(candidato.candidate())
        .map(texto ->
            new Candidato(
                new CandidatoIce(
                    texto,
                    candidato.sdpMid(),
                    candidato.sdpMLineIndex(),
                    candidato.usernameFragment())));
  }

  private static Optional<String> relaySemOrigem(String candidato) {
    List<String> campos = List.of(candidato.strip().split("\\s+"));
    if (campos.size() < CAMPOS_FIXOS
        || !comecaCom(campos.getFirst(), PREFIXO_DO_CANDIDATO)
        || !campos.get(POSICAO_DE_TYP).equalsIgnoreCase("typ")
        || !campos.get(POSICAO_DO_TIPO).equalsIgnoreCase("relay")) {
      return Optional.empty();
    }
    StringBuilder limpo =
        new StringBuilder(String.join(" ", campos.subList(0, CAMPOS_FIXOS))).append(ORIGEM_ZERADA);
    for (int i = CAMPOS_FIXOS; i + 1 < campos.size(); i += 2) {
      if (EXTENSOES_SEM_ENDERECO.contains(campos.get(i).toLowerCase(Locale.ROOT))) {
        limpo.append(' ').append(campos.get(i)).append(' ').append(campos.get(i + 1));
      }
    }
    return Optional.of(limpo.toString());
  }

  private static String limparSdp(String sdp) {
    StringBuilder limpo = new StringBuilder(sdp.length());
    Matcher linhas = LINHA.matcher(sdp);
    while (linhas.find()) {
      limparLinha(linhas.group(1)).ifPresent(linha -> limpo.append(linha).append(linhas.group(2)));
    }
    return limpo.toString();
  }

  private static Optional<String> limparLinha(String linha) {
    if (comecaCom(linha, "a=" + PREFIXO_DO_CANDIDATO)) {
      return relaySemOrigem(linha.substring("a=".length())).map(candidato -> "a=" + candidato);
    }
    if (comecaCom(linha, "c=")) {
      return Optional.of("c=" + CONEXAO_ZERADA);
    }
    Matcher rtcp = RTCP.matcher(linha);
    if (rtcp.matches() && !rtcp.group(2).isBlank()) {
      String porta = Objects.requireNonNullElse(rtcp.group(1), PORTA_SEM_USO);
      return Optional.of("a=rtcp:" + porta + " " + CONEXAO_ZERADA);
    }
    return Optional.of(linha);
  }

  private static boolean comecaCom(String texto, String prefixo) {
    return texto.regionMatches(true, 0, prefixo, 0, prefixo.length());
  }
}
