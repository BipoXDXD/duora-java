package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A fila sem ninguém compatível: o estado vazio é dito como é, "Sair da fila" tira a pessoa de
 * verdade e os horários com mais gente só aparecem com amostra (conta de teste não entra nela).
 */
class FilaVaziaIT extends ContaE2eBase {

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;

  @Test
  void estadoVazioHonestoESair(Participantes participantes) {
    EncontrarPagina ana = comPerfil(participantes, "Ana");
    ana.abrir(raiz()).entrarNaFilaPublica();
    assertThat(ana.estado()).hasText(FilaPublicaIT.TEXTO_VAZIO);

    ana.sairDaFila();

    assertThat(ana.page()).hasURL(raiz() + "encontrar");
    assertThat(ana.botaoEntrarNaFila()).isVisible();
    assertThat(ana.page().request().get(raiz() + "api/fila").status()).isEqualTo(404);
  }

  @Test
  void horariosComMaisGenteSoComAmostra(Participantes participantes) {
    EncontrarPagina ana = comPerfil(participantes, "Ana");

    ana.abrir(raiz());

    assertThat(ana.botaoEntrarNaFila()).isVisible();
    assertThat(ana.horariosComMaisGente()).hasCount(0);
  }

  private EncontrarPagina comPerfil(Participantes participantes, String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    return EncontrarPagina.de(Contas.comConta(participantes.novo(), conta, raiz()));
  }
}
