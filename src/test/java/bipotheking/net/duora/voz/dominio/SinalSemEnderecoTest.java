package bipotheking.net.duora.voz.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.voz.SinalDeVoz;
import bipotheking.net.duora.voz.SinalDeVoz.Candidato;
import bipotheking.net.duora.voz.SinalDeVoz.CandidatoIce;
import bipotheking.net.duora.voz.SinalDeVoz.Descricao;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SinalSemEnderecoTest {

  private static final String RELAY = "candidate:3 1 udp 8331263 198.51.100.9 41000 typ relay";
  private static final String RELAY_LIMPO = RELAY + " raddr 0.0.0.0 rport 0";

  /** Endereços de quem está na chamada; 198.51.100.9 é o relay e pode aparecer. */
  private static final List<String> ENDERECOS_DE_PARTICIPANTE =
      List.of(
          "203.0.113.7", "192.168.0.10", "2001:db8::7", "fe80::7", "3f1c9a2e.local", "10.9.8.7");

  @ParameterizedTest
  @ValueSource(
      strings = {
        "candidate:1 1 udp 2122260223 192.168.0.10 50000 typ host generation 0 ufrag ab",
        "candidate:1 1 udp 2122260223 2001:db8::7 50000 typ host",
        "candidate:1 1 udp 2122260223 3f1c9a2e.local 50000 typ host",
        "candidate:1 1 tcp 1518280447 192.168.0.10 9 typ host tcptype active",
        "candidate:2 1 udp 1686052607 203.0.113.7 50000 typ srflx raddr 192.168.0.10 rport 50000",
        "candidate:2 1 udp 1686052607 203.0.113.7 50000 typ prflx raddr 0.0.0.0 rport 0",
        "candidate:1 1 UDP 2122260223 192.168.0.10 50000 TYP HOST",
        "candidate:1 1 udp 1 203.0.113.7 50000 typ outro",
        "candidate:1 1 udp 1 203.0.113.7 50000 typ host typ relay",
        "candidate:1 1 udp 1 203.0.113.7 50000",
        "203.0.113.7",
        "typ relay",
        " "
      })
  void candidatoQueNaoEhRelayNaoPassa(String candidato) {
    assertThat(SinalSemEndereco.limpar(candidato(candidato))).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        " raddr 203.0.113.7 rport 50000",
        " raddr 2001:db8::7 rport 50000",
        " RADDR 203.0.113.7 RPORT 50000",
        " rport 50000 raddr 203.0.113.7",
        "  raddr  203.0.113.7  rport  50000",
        " raddr 203.0.113.7",
        " raddr 203.0.113.7 rport 50000 raddr 192.168.0.10 rport 1",
        " raddr 203.0.113.7 rport 50000 endereco-real 203.0.113.7",
        ""
      })
  void relayPassaSemOEnderecoDeQuemFala(String origem) {
    assertThat(textoLimpo(RELAY + origem)).isEqualTo(RELAY_LIMPO);
  }

  @Test
  void relayMantemAsExtensoesConhecidas() {
    String extensoes = " generation 0 ufrag ab+/ network-id 1 network-cost 50";

    assertThat(textoLimpo(RELAY + " raddr 203.0.113.7 rport 50000" + extensoes))
        .isEqualTo(RELAY_LIMPO + extensoes);
  }

  @Test
  void relayMantemAReferenciaDaMidia() {
    var sinal = new Candidato(new CandidatoIce(RELAY, "0", 0, "ab"));

    assertThat(SinalSemEndereco.limpar(sinal))
        .contains(new Candidato(new CandidatoIce(RELAY_LIMPO, "0", 0, "ab")));
  }

  @Test
  void fimDosCandidatosPassa() {
    assertThat(SinalSemEndereco.limpar(new Candidato(null))).contains(new Candidato(null));
    assertThat(SinalSemEndereco.limpar(candidato(""))).contains(candidato(""));
  }

  @ParameterizedTest
  @ValueSource(strings = {"\r\n", "\n"})
  void sdpFicaSoComORelayLimpoEAsDemaisLinhasIguais(String quebra) {
    String sdp =
        String.join(
            quebra,
            "v=0",
            "o=- 123 2 IN IP4 127.0.0.1",
            "s=-",
            "c=IN IP6 2001:db8::7",
            "t=0 0",
            "m=audio 50000 UDP/TLS/RTP/SAVPF 111",
            "c=IN IP4 203.0.113.7",
            "a=rtcp:50001 IN IP4 203.0.113.7",
            "a=candidate:1 1 udp 2122260223 192.168.0.10 50000 typ host generation 0",
            "a=candidate:1 1 udp 2122260223 fe80::7 50000 typ host generation 0",
            "a=CANDIDATE:1 1 udp 2122260223 3f1c9a2e.local 50000 TYP HOST",
            "a=candidate:2 1 udp 1 203.0.113.7 50000 typ srflx raddr 10.9.8.7 rport 50000",
            "a=" + RELAY + " raddr 203.0.113.7 rport 50000",
            "a=end-of-candidates",
            "a=ice-ufrag:ab",
            "a=rtcp-mux",
            "a=rtcp-fb:111 transport-cc",
            "a=fmtp:111 minptime=10;useinbandfec=1",
            "");
    String esperado =
        String.join(
            quebra,
            "v=0",
            "o=- 123 2 IN IP4 127.0.0.1",
            "s=-",
            "c=IN IP4 0.0.0.0",
            "t=0 0",
            "m=audio 50000 UDP/TLS/RTP/SAVPF 111",
            "c=IN IP4 0.0.0.0",
            "a=rtcp:50001 IN IP4 0.0.0.0",
            "a=" + RELAY_LIMPO,
            "a=end-of-candidates",
            "a=ice-ufrag:ab",
            "a=rtcp-mux",
            "a=rtcp-fb:111 transport-cc",
            "a=fmtp:111 minptime=10;useinbandfec=1",
            "");

    Optional<SinalDeVoz> limpo = SinalSemEndereco.limpar(new Descricao("offer", sdp));

    assertThat(limpo).contains(new Descricao("offer", esperado));
    assertThat(((Descricao) limpo.orElseThrow()).sdp())
        .doesNotContain(ENDERECOS_DE_PARTICIPANTE)
        .contains("198.51.100.9");
  }

  @ParameterizedTest
  @CsvSource({
    "a=rtcp:9, a=rtcp:9",
    "a=rtcp:9 IN IP6 2001:db8::7, a=rtcp:9 IN IP4 0.0.0.0",
    "a=rtcp: 203.0.113.7, a=rtcp:9 IN IP4 0.0.0.0",
    "a=rtcp:203.0.113.7, a=rtcp:9 IN IP4 0.0.0.0",
    "A=RTCP:9 IN IP4 203.0.113.7, a=rtcp:9 IN IP4 0.0.0.0",
    "c=203.0.113.7, c=IN IP4 0.0.0.0"
  })
  void linhaDeEnderecoForaDoPadraoTambemELimpa(String linha, String esperada) {
    String midia = "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n";

    assertThat(SinalSemEndereco.limpar(new Descricao("answer", midia + linha)))
        .contains(new Descricao("answer", midia + esperada));
  }

  @Test
  void sdpSemEnderecoNaoMuda() {
    var sinal =
        new Descricao("offer", "v=0\r\ns=-\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=sendrecv");

    assertThat(SinalSemEndereco.limpar(sinal)).contains(sinal);
  }

  private static Candidato candidato(String texto) {
    return new Candidato(new CandidatoIce(texto, "0", 0, null));
  }

  private static String textoLimpo(String candidato) {
    Candidato limpo = (Candidato) SinalSemEndereco.limpar(candidato(candidato)).orElseThrow();
    return limpo.candidato().candidate();
  }
}
