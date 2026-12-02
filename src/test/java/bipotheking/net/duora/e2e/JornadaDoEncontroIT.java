package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C1;
import static bipotheking.net.duora.e2e.TerracoPagina.Lugar.C2;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.BANCO;
import static bipotheking.net.duora.e2e.TerracoPagina.Peca.TELESCOPIO;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.sala.Fila;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Jornada ponta a ponta: fila pública pareia o par, chat troca texto e links com aviso de saída,
 * encerramento por acordo leva os dois à decisão privada e o sim mútuo cria conexão.
 */
@Import(EncontrosDeTeste.class)
class JornadaDoEncontroIT extends ContaE2eBase {

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private EncontrosDeTeste encontros;
  @Autowired private Fila fila;
  @Autowired private Conexoes conexoes;

  private final List<ContaId> criadas = new ArrayList<>();
  private final Map<TerracoPagina, EncontroDaContaPagina> paginas = new LinkedHashMap<>();

  @DynamicPropertySource
  static void cicloCurto(DynamicPropertyRegistry registro) {
    registro.add("duora.pareamento.ciclo", () -> "PT1S");
  }

  @AfterEach
  void limpar() throws Throwable {
    List<Executable> etapas = new ArrayList<>();
    criadas.forEach(id -> etapas.add(() -> fila.desistir(id)));
    etapas.addAll(EncontroDaContaPagina.limpezas(paginas.values(), raiz()));
    LimpezaDeJornada.executar(etapas);
  }

  @Test
  void filaPublicaPareaChatComLinkAvisoDeSaidaEEncerramentoEmComumAcordoCriaConexao(
      Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);

    EncontrarPagina.de(terracoAna).abrir(raiz()).entrarNaFilaPublica();
    EncontrarPagina.de(terracoBruno).abrir(raiz()).entrarNaFilaPublica();

    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    EncontroPagina ana = EncontroPagina.de(terracoAna);
    EncontroPagina bruno = EncontroPagina.de(terracoBruno);

    for (TerracoPagina pessoa : List.of(terracoAna, terracoBruno)) {
      assertThat(pessoa.botao("Sair")).isVisible();
      assertThat(pessoa.botao("Denunciar")).isVisible();
      assertThat(pessoa.botao("Bloquear")).isVisible();
    }

    boolean anaNoAssentoA = terracoAna.itemDoInventario(TELESCOPIO).count() > 0;
    terracoAna.colocar(anaNoAssentoA ? TELESCOPIO : BANCO, anaNoAssentoA ? C1 : C2, "Ana");
    assertThat(
            terracoBruno.pecaNoTerraco(
                anaNoAssentoA ? TELESCOPIO : BANCO, "Ana", anaNoAssentoA ? C1 : C2))
        .isVisible();

    ana.enviarMensagem("Oi Bruno! Veja https://exemplo.com/guia");
    assertThat(bruno.conversa()).containsText("Oi Bruno!");
    assertThat(bruno.linkNaConversa("exemplo.com")).isVisible();

    bruno.linkNaConversa("exemplo.com").click();
    assertThat(bruno.dialogoAvisoDeSaida()).isVisible();
    assertThat(bruno.dialogoAvisoDeSaida()).containsText("Este link leva para exemplo.com.");
    var abrir = bruno.linkAbrirExterno("exemplo.com");
    assertThat(abrir).hasAttribute("href", "https://exemplo.com/guia");
    assertThat(abrir).hasAttribute("target", "_blank");
    assertThat(abrir).hasAttribute("rel", "noopener noreferrer nofollow ugc");
    bruno.voltarDoAvisoDeSaida();
    assertThat(bruno.dialogoAvisoDeSaida()).hasCount(0);

    ana.pedirParaEncerrar();
    assertThat(terracoBruno.botao("Encerrar")).isVisible();
    bruno.aceitarEncerramento();

    assertThat(ana.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(bruno.page()).hasURL(Pattern.compile("/encontros/.+/decisao"));
    assertThat(ana.tituloDecisao()).hasText("Quer continuar a conversa com Bruno?");
    assertThat(bruno.tituloDecisao()).hasText("Quer continuar a conversa com Ana?");

    ana.votarSim();
    assertThat(ana.respostaRegistrada("Bruno")).isVisible();
    assertThat(conexoes.ativaEntre(contaAna.id(), contaBruno.id())).isEmpty();

    bruno.votarSim();
    assertThat(ana.tituloConectaram()).isVisible();
    assertThat(bruno.tituloConectaram()).isVisible();
    assertThat(conexoes.ativaEntre(contaAna.id(), contaBruno.id())).isPresent();
  }

  @Test
  void celularMantemAcoesDeSegurancaSempreVisiveisEntreAbas(Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    encontros.parear(contaAna, contaBruno);
    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);
    terracoAna.page().setViewportSize(390, 844);

    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina.de(terracoBruno).abrir(raiz());

    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoAna.botao("Sair")).isVisible();
    assertThat(terracoAna.botao("Denunciar")).isVisible();
    assertThat(terracoAna.botao("Bloquear")).isVisible();

    ana.abaConversa().click();
    assertThat(ana.campoMensagem()).isVisible();
    assertThat(terracoAna.botao("Enviar")).isVisible();
    assertThat(terracoAna.botao("Sair")).isVisible();
    assertThat(terracoAna.botao("Denunciar")).isVisible();
    assertThat(terracoAna.botao("Bloquear")).isVisible();
  }

  @Test
  void outroEncontroPermiteVoltarParaAFilaESeEncontrarDeNovo(Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    encontros.parear(contaAna, contaBruno);
    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);

    EncontroPagina ana = EncontroPagina.de(terracoAna).abrir(raiz());
    EncontroPagina bruno = EncontroPagina.de(terracoBruno).abrir(raiz());
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    ana.pedirParaEncerrar();
    bruno.aceitarEncerramento();
    assertThat(ana.tituloDecisao()).isVisible();
    assertThat(bruno.tituloDecisao()).isVisible();

    ana.votarOutroEncontro();
    bruno.votarOutroEncontro();
    assertThat(ana.respostaRegistrada("Bruno")).isVisible();
    assertThat(bruno.respostaRegistrada("Ana")).isVisible();

    EncontrarPagina.de(terracoAna).abrir(raiz()).entrarNaFilaPublica();
    EncontrarPagina.de(terracoBruno).abrir(raiz()).entrarNaFilaPublica();

    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();
    assertThat(terracoAna.botao("Enviar")).isVisible();
  }

  private ContaDeTeste criarConta(String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    criadas.add(conta.id());
    return conta;
  }

  private TerracoPagina comConta(Participantes participantes, ContaDeTeste conta) {
    TerracoPagina pagina = Contas.comConta(participantes.novo(), conta, raiz());
    paginas.put(pagina, new EncontroDaContaPagina(pagina));
    return pagina;
  }
}
