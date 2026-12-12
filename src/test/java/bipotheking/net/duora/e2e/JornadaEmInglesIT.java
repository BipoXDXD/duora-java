package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.Fila;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * O site com o cookie {@code idioma=en}: cada tela abre pelo título em inglês e não mostra nem lê
 * em voz alta nada em português, e duas pessoas vão da fila à conexão sem sair do inglês.
 */
class JornadaEmInglesIT extends ContaE2eBase {

  /** Palavras sem acento que só existem em português e são comuns nas telas. */
  private static final Set<String> COMUNS =
      Set.of(
          "agora",
          "ainda",
          "aqui",
          "cancelar",
          "conta",
          "convite",
          "criar",
          "das",
          "dos",
          "ela",
          "ele",
          "em",
          "encontro",
          "entrar",
          "enviar",
          "fechar",
          "fila",
          "foto",
          "mensagem",
          "meu",
          "minha",
          "nome",
          "outra",
          "para",
          "pela",
          "pelo",
          "perfil",
          "pessoa",
          "quando",
          "sair",
          "sem",
          "seu",
          "sua",
          "terraço",
          "uma",
          "voltar",
          "voz");

  private static final Pattern ACENTO = Pattern.compile("[áàâãéêíóôõúç]");
  private static final Pattern PALAVRA = Pattern.compile("\\p{L}+");

  /** O órgão brasileiro, as cidades e os endereços ficam como são nos dois idiomas. */
  private static final Pattern NAO_SE_TRADUZ =
      Pattern.compile(
          "\\S+@\\S+|/denunciar|Brasília|São Paulo|Autoridade Nacional de Proteção de Dados");

  /** O que a pessoa vê, mais o título da aba e os nomes que o leitor de tela anuncia. */
  private static final String TEXTOS_DA_TELA =
      """
      () => [
        document.title,
        document.body.innerText,
        ...[...document.body.querySelectorAll('*')].flatMap((e) =>
          ['aria-label', 'aria-description', 'alt', 'title', 'placeholder']
            .map((nome) => e.getAttribute(nome) ?? '')),
      ].join('\\n')
      """;

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private Fila fila;

  private final List<ContaId> criadas = new ArrayList<>();
  private final List<EncontroDaContaPagina> paginas = new ArrayList<>();

  @DynamicPropertySource
  static void cicloCurto(DynamicPropertyRegistry registro) {
    registro.add("duora.pareamento.ciclo", () -> "PT1S");
  }

  @AfterEach
  void limpar() throws Throwable {
    List<Executable> etapas = new ArrayList<>();
    criadas.forEach(id -> etapas.add(() -> fila.desistir(id)));
    etapas.addAll(EncontroDaContaPagina.limpezas(paginas, raiz()));
    LimpezaDeJornada.executar(etapas);
  }

  @ParameterizedTest
  @CsvSource({
    "entrar, Sign in to Duora",
    "termos, Terms of Use",
    "privacidade, Privacy Policy",
    "seguranca, Safety Center",
    "denunciar, Report",
  })
  void telaPublica(String caminho, String titulo, Participantes participantes) {
    Page page = emIngles(participantes).page();
    TurnstileFalso.instalar(page);

    page.navigate(raiz() + caminho);

    assertThat(tituloDe(page)).containsText(titulo);
    assertSoIngles(page);
    assertThat(page.evaluate("() => document.documentElement.lang")).isEqualTo("en-US");
  }

  @ParameterizedTest
  @CsvSource({
    "conta, My account",
    "perfil, My profile",
    "perfil/preferencias, Hangout preferences",
    "encontrar, Meet someone",
    "encontrar/convite, Create invite",
    "conexoes, Connections",
  })
  void telaDeQuemEntrou(String caminho, String titulo, Participantes participantes) {
    Page page = comConta(participantes, "Ana").page();

    page.navigate(raiz() + caminho);

    assertThat(tituloDe(page)).containsText(titulo);
    assertSoIngles(page);
  }

  @Test
  void terracoAberto(Participantes participantes) {
    TerracoPagina ana = emIngles(participantes).abrir(raiz());

    assertThat(ana.botao("Create a terrace")).isVisible();
    assertSoIngles(ana.page());

    ana.page().getByLabel("Your nickname").fill("Ana");
    ana.botao("Create a terrace").click();

    assertThat(ana.botao("Copy invite")).isVisible();
    assertSoIngles(ana.page());
  }

  @Test
  void daFilaAConexao(Participantes participantes) {
    TerracoPagina ana = comConta(participantes, "Ana");
    TerracoPagina bruno = comConta(participantes, "Bruno");

    ana.abrir(raiz() + "encontrar").botao("Join the queue").click();
    assertThat(tituloDe(ana.page())).hasText("In the queue");
    assertSoIngles(ana.page());
    bruno.abrir(raiz() + "encontrar").botao("Join the queue").click();

    for (TerracoPagina pessoa : List.of(ana, bruno)) {
      assertThat(pessoa.botao("Ask to end")).isVisible();
      assertThat(pessoa.botao("Report")).isVisible();
      assertSoIngles(pessoa.page());
    }

    ana.page().getByLabel("Message", new Page.GetByLabelOptions().setExact(true)).fill("Hi!");
    ana.botao("Send").click();
    assertThat(bruno.page().getByText("Hi!", new Page.GetByTextOptions().setExact(true)))
        .isVisible();

    ana.botao("Ask to end").click();
    bruno.botao("End").click();
    for (TerracoPagina pessoa : List.of(ana, bruno)) {
      assertThat(tituloDe(pessoa.page())).containsText("Want to keep talking with");
      assertSoIngles(pessoa.page());
    }

    ana.botao("Yes, I want to connect").click();
    assertThat(ana.page().getByText("Your answer is saved.")).isVisible();
    bruno.botao("Yes, I want to connect").click();
    for (TerracoPagina pessoa : List.of(ana, bruno)) {
      assertThat(tituloDe(pessoa.page())).hasText("You two are connected.");
      assertSoIngles(pessoa.page());
    }
  }

  private TerracoPagina comConta(Participantes participantes, String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    criadas.add(conta.id());
    TerracoPagina pagina = Contas.comConta(emIngles(participantes), conta, raiz());
    paginas.add(new EncontroDaContaPagina(pagina));
    return pagina;
  }

  private TerracoPagina emIngles(Participantes participantes) {
    TerracoPagina pagina = participantes.novo();
    pagina.page().context().addCookies(List.of(new Cookie("idioma", "en").setUrl(raiz())));
    return pagina;
  }

  private static Locator tituloDe(Page page) {
    return page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(1));
  }

  private static void assertSoIngles(Page page) {
    String textos = NAO_SE_TRADUZ.matcher((String) page.evaluate(TEXTOS_DA_TELA)).replaceAll(" ");
    List<String> emPortugues =
        PALAVRA
            .matcher(textos)
            .results()
            .map(achado -> achado.group().toLowerCase(Locale.ROOT))
            .filter(palavra -> ACENTO.matcher(palavra).find() || COMUNS.contains(palavra))
            .distinct()
            .toList();

    assertThat(emPortugues).as("Português em " + page.url()).isEmpty();
  }
}
