package bipotheking.net.duora.texto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.TipoDeErro;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TextoDeUsuarioTest {

  @Test
  void nuloVazioESoEspacosSaoRecusados() {
    for (String invalido : new String[] {null, "", "   ", "\n\t  "}) {
      assertThatThrownBy(() -> TextoDeUsuario.validar(invalido, 500))
          .isInstanceOf(ErroDeNegocio.class)
          .satisfies(erro -> {
            ErroDeNegocio negocio = (ErroDeNegocio) erro;
            assertThat(negocio.codigo()).isEqualTo(CodigoTexto.TEXTO_INVALIDO);
            assertThat(negocio.codigo().tipo()).isEqualTo(TipoDeErro.REGRA_DE_NEGOCIO);
          });
    }
  }

  @Test
  void aparaEspacosExternosEPermiteQuebraDeLinha() {
    assertThat(TextoDeUsuario.validar("  oi\ntudo bem?  ", 500)).isEqualTo("oi\ntudo bem?");
  }

  @Test
  void contaPorCodePointsInclusiveEmoji() {
    String quinhentos = "a".repeat(500);
    String quinhentosEmojis = "😀".repeat(500);

    assertThat(TextoDeUsuario.validar(quinhentos, 500)).hasSize(500);
    assertThat(TextoDeUsuario.validar(quinhentosEmojis, 500)).isEqualTo(quinhentosEmojis);
    assertThatThrownBy(() -> TextoDeUsuario.validar("a".repeat(501), 500))
        .isInstanceOf(ErroDeNegocio.class)
        .extracting(e -> ((ErroDeNegocio) e).codigo())
        .isEqualTo(CodigoTexto.TEXTO_INVALIDO);
    assertThatThrownBy(() -> TextoDeUsuario.validar("😀".repeat(501), 500))
        .isInstanceOf(ErroDeNegocio.class)
        .extracting(e -> ((ErroDeNegocio) e).codigo())
        .isEqualTo(CodigoTexto.TEXTO_INVALIDO);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "oi\u0000mundo",
        "oi\u0007mundo",
        "oi\u001Fmundo",
        "oi\u007Fmundo",
        "oi\u0085mundo",
        "oi\u202Emundo",
        "oi\u2066mundo",
        "oi\u2069mundo"
      })
  void bloqueiaControlesEBidi(String texto) {
    assertThatThrownBy(() -> TextoDeUsuario.validar(texto, 500))
        .isInstanceOf(ErroDeNegocio.class)
        .extracting(e -> ((ErroDeNegocio) e).codigo())
        .isEqualTo(CodigoTexto.TEXTO_INVALIDO);
  }
}
