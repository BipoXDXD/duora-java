package bipotheking.net.duora.conexao.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class RegrasDeDecisaoTest {

  static Stream<Arguments> casos() {
    return Stream.of(
        Arguments.of(
            Optional.of(Resposta.SIM), Optional.of(Resposta.SIM), DesfechoDaDecisao.CONEXAO),
        Arguments.of(Optional.of(Resposta.SIM), Optional.empty(), DesfechoDaDecisao.PENDENTE),
        Arguments.of(Optional.empty(), Optional.of(Resposta.SIM), DesfechoDaDecisao.PENDENTE),
        Arguments.of(Optional.empty(), Optional.empty(), DesfechoDaDecisao.PENDENTE),
        Arguments.of(
            Optional.of(Resposta.OUTRO_ENCONTRO), Optional.empty(), DesfechoDaDecisao.PENDENTE),
        Arguments.of(Optional.of(Resposta.NAO), Optional.empty(), DesfechoDaDecisao.VETO),
        Arguments.of(Optional.empty(), Optional.of(Resposta.NAO), DesfechoDaDecisao.VETO),
        Arguments.of(Optional.of(Resposta.SIM), Optional.of(Resposta.NAO), DesfechoDaDecisao.VETO),
        Arguments.of(
            Optional.of(Resposta.OUTRO_ENCONTRO),
            Optional.of(Resposta.NAO),
            DesfechoDaDecisao.VETO),
        Arguments.of(Optional.of(Resposta.NAO), Optional.of(Resposta.NAO), DesfechoDaDecisao.VETO),
        Arguments.of(
            Optional.of(Resposta.SIM),
            Optional.of(Resposta.OUTRO_ENCONTRO),
            DesfechoDaDecisao.REENCONTRO_LIBERADO),
        Arguments.of(
            Optional.of(Resposta.OUTRO_ENCONTRO),
            Optional.of(Resposta.OUTRO_ENCONTRO),
            DesfechoDaDecisao.REENCONTRO_LIBERADO));
  }

  @ParameterizedTest
  @MethodSource("casos")
  void calculaDesfecho(Optional<Resposta> a, Optional<Resposta> b, DesfechoDaDecisao esperado) {
    assertThat(RegrasDeDecisao.desfecho(a, b)).isEqualTo(esperado);
  }
}
