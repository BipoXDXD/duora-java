package bipotheking.net.duora.moderacao.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.moderacao.CodigoModeracao;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NotaTest {

  @Test
  void aceitaVazioComoAusenteEAparaPontasPreservandoQuebraDeLinha() {
    assertThat(Nota.de(null)).isEmpty();
    assertThat(Nota.de("   \n\t ")).isEmpty();
    assertThat(Nota.de("  linha 1\nlinha 2  ")).contains(new Nota("linha 1\nlinha 2"));
  }

  @Test
  void contaCodePointsParaPermitir500EmojisERecusar501() {
    String emoji = "\uD83D\uDE00";
    String exatos500 = emoji.repeat(500);
    String excedente501 = emoji.repeat(501);

    assertThat(new Nota(exatos500).valor()).isEqualTo(exatos500);
    assertThatThrownBy(() -> new Nota(excedente501))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.NOTA_INVALIDA));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "abc\u0000def",
        "abc\rdef",
        "abc\u0007def",
        "abc\u007Fdef",
        "abc\u009Fdef",
        "abc\u202Edef",
        "abc\u2066def"
      })
  void recusaControlesEBidi(String entrada) {
    assertThatThrownBy(() -> Nota.de(entrada))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoModeracao.NOTA_INVALIDA));
  }
}
