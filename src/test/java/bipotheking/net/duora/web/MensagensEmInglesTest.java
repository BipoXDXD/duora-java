package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.TextosDeMotivo;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.nucleo.CodigoDeErro;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.ReflectionUtils;
import tools.jackson.databind.json.JsonMapper;

class MensagensEmInglesTest {

  private final MensagensEmIngles ingles = new MensagensEmIngles(JsonMapper.builder().build());

  @Test
  void todaFraseDosCodigosDeErroTemInglesDiferenteDoPortugues() {
    List<CodigoDeErro> codigos = codigosDeErro();
    assertThat(codigos).hasSizeGreaterThan(100);

    TreeSet<String> semTraducao = new TreeSet<>();
    for (CodigoDeErro codigo : codigos) {
      conferir(codigo.titulo(), semTraducao);
      if (ReflectionUtils.findField(codigo.getClass(), "mensagem") != null
          && ReflectionTestUtils.getField(codigo, "mensagem") instanceof String mensagem) {
        conferir(mensagem, semTraducao);
      }
    }

    assertThat(semTraducao).as("frases sem inglês em " + MensagensEmIngles.ARQUIVO).isEmpty();
  }

  /** O {@code motivo} também aceita texto livre, então só este teste acusa um fixo sem inglês. */
  @Test
  void todoMotivoFixoDeSancaoTemIngles() {
    TreeSet<String> semTraducao = new TreeSet<>();
    for (MotivoDenuncia denuncia : MotivoDenuncia.values()) {
      conferir(TextosDeMotivo.para(denuncia), semTraducao);
      for (MotivoBanimento banimento : MotivoBanimento.values()) {
        conferir(TextosDeMotivo.para(banimento, denuncia), semTraducao);
      }
    }

    assertThat(semTraducao).isEmpty();
  }

  @Test
  void fraseQueComecaComApelidoMantemOApelido() {
    assertThat(ingles.de("Zé {} $1 acabou de usar este lugar."))
        .contains("Zé {} $1 just took this spot.");
  }

  private void conferir(String portugues, TreeSet<String> semTraducao) {
    if (ingles
        .de(portugues)
        .filter(texto -> !texto.isBlank() && !texto.equals(portugues))
        .isEmpty()) {
      semTraducao.add(portugues);
    }
  }

  private static List<CodigoDeErro> codigosDeErro() {
    return new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("bipotheking.net.duora")
            .stream()
            .filter(classe -> classe.isEnum() && classe.isAssignableTo(CodigoDeErro.class))
            .map(JavaClass::reflect)
            .flatMap(classe -> List.of(classe.getEnumConstants()).stream())
            .map(CodigoDeErro.class::cast)
            .toList();
  }
}
