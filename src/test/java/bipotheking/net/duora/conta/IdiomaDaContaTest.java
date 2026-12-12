package bipotheking.net.duora.conta;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.web.BancoDeTeste;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class IdiomaDaContaTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private IdiomaDaConta idiomas;

  @Test
  void devolveOIdiomaGravadoNaConta() {
    ContaId portugues = contas.criarAtiva().id();
    ContaId ingles = contas.criarAtiva().id();
    contas.usarIngles(ingles);

    assertThat(idiomas.de(portugues)).isEqualTo(Idioma.PT);
    assertThat(idiomas.de(ingles)).isEqualTo(Idioma.EN);
  }

  @Test
  void contaInexistenteDaPortugues() {
    assertThat(idiomas.de(new ContaId(UUID.randomUUID()))).isEqualTo(Idioma.PT);
  }
}
