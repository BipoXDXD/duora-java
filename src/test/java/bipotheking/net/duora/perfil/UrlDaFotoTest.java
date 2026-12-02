package bipotheking.net.duora.perfil;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.web.Variante;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UrlDaFotoTest {

  @Test
  void extraiIdDaUrlBorrada() {
    FotoId id = new FotoId(UUID.fromString("0193f1c2-7a4b-7c3d-8e5f-0a1b2c3d4e5f"));

    String url = UrlDaFoto.borrada(id);

    assertThat(url).isEqualTo(UrlDaFoto.de(id, Variante.BORRADA));
    assertThat(UrlDaFoto.idDeBorrada(url)).contains(id);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "/api/fotos/borrada",
        "/api/fotos/0193f1c2-7a4b-7c3d-8e5f-0a1b2c3d4e5f/nitida",
        "/api/fotos/nao-uuid/borrada",
        "https://externo.invalid/api/fotos/0193f1c2-7a4b-7c3d-8e5f-0a1b2c3d4e5f/borrada",
        "/api/fotos//borrada"
      })
  void rejeitaUrlsForaDoContrato(String entrada) {
    assertThat(UrlDaFoto.idDeBorrada(entrada)).isEmpty();
  }
}
