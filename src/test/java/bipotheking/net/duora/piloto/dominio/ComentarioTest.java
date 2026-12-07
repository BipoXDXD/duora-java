package bipotheking.net.duora.piloto.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.piloto.CodigoPiloto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ComentarioTest {

  @Test
  void nuloOuSoEspacosViraVazio() {
    assertThat(Comentario.de(null)).isEmpty();
    assertThat(Comentario.de("")).isEmpty();
    assertThat(Comentario.de("   \n\t  ")).isEmpty();
  }

  @Test
  void aceitaQuebraDeLinhaEMantemConteudoNormalizado() {
    Comentario comentario = Comentario.de("  Gostei muito!\nVoltaria sim.  ").orElseThrow();

    assertThat(comentario.valor()).isEqualTo("Gostei muito!\nVoltaria sim.");
  }

  @Test
  void contaPorCodePointsAte500Emojis() {
    String emoji = "\uD83D\uDE0A";
    String com500 = emoji.repeat(500);
    String com501 = emoji.repeat(501);

    assertThat(Comentario.de(com500)).isPresent();
    assertThatThrownBy(() -> Comentario.de(com501))
        .isInstanceOf(ErroDeNegocio.class)
        .extracting(e -> ((ErroDeNegocio) e).codigo())
        .isEqualTo(CodigoPiloto.COMENTARIO_INVALIDO);
  }

  @ParameterizedTest
  @ValueSource(strings = {"oi\0", "oi\rtudo", "oi\ttudo", "oi\u007Ftudo", "oi\u202Etudo"})
  void recusaCaracteresDeControleEBidi(String texto) {
    assertThatThrownBy(() -> Comentario.de(texto))
        .isInstanceOf(ErroDeNegocio.class)
        .extracting(e -> ((ErroDeNegocio) e).codigo())
        .isEqualTo(CodigoPiloto.COMENTARIO_INVALIDO);
  }
}
