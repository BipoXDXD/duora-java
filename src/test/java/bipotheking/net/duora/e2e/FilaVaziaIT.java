package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.Fila;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A fila sem ninguém compatível: o estado vazio é dito como é, "Sair da fila" tira a pessoa de
 * verdade e os horários com mais gente só aparecem com amostra (conta de teste não entra nela).
 */
class FilaVaziaIT extends ContaE2eBase {

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private Fila fila;

  /** Quem entrou neste teste: se ele falhar antes de sair, não vira par de outra classe. */
  private final List<ContaId> criadas = new ArrayList<>();

  private final List<EncontroDaContaPagina> paginas = new ArrayList<>();

  @AfterEach
  void tirarDaFila() throws Throwable {
    List<Executable> etapas = new ArrayList<>();
    criadas.forEach(conta -> etapas.add(() -> fila.desistir(conta)));
    etapas.addAll(EncontroDaContaPagina.limpezas(paginas, raiz()));
    LimpezaDeJornada.executar(etapas);
  }

  @Test
  void estadoVazioHonestoESair(Participantes participantes) {
    EncontrarPagina ana = comPerfil(participantes, "Ana");
    ana.abrir(raiz()).entrarNaFilaPublica();
    assertThat(ana.estado()).hasText(FilaPublicaIT.TEXTO_VAZIO);
    assertThat(ana.page().request().get(raiz() + "api/encontro").status()).isEqualTo(204);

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
    criadas.add(conta.id());
    TerracoPagina pagina = Contas.comConta(participantes.novo(), conta, raiz());
    paginas.add(new EncontroDaContaPagina(pagina));
    return EncontrarPagina.de(pagina);
  }
}
