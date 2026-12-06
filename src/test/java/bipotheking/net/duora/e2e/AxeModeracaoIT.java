package bipotheking.net.duora.e2e;

import static bipotheking.net.duora.e2e.Axe.assertSemViolacoes;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.moderacao.Moderacao;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.notificacao.infra.EmailNoLog;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.ImagemProcessada;
import bipotheking.net.duora.web.ProcessadorDeImagem;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/**
 * Varredura WCAG 2.2 AA (axe-core) e conferência de ausência de rolagem horizontal em mobile
 * ({@code 390x844}) em todas as rotas de segurança, conta indisponível, recurso e painel
 * administrativo.
 */
@TestPropertySource(
    properties = {
      "duora.admin.emails=mod1@real.example,mod2@real.example",
      "duora.admin.sessao-maxima=PT12H"
    })
class AxeModeracaoIT extends ContaE2eBase {

  private static final Pattern LINK_RECURSO = Pattern.compile("/recurso#t=([A-Za-z0-9_-]+)");
  private static final LocalDate NASCIMENTO = LocalDate.of(1991, 8, 12);

  @Autowired private ContasDeTeste contas;
  @Autowired private JdbcClient jdbc;
  @Autowired private Moderacao moderacao;
  @Autowired private CanalDeEventos canalDeEventos;
  @Autowired private DespachanteDaOutbox despachante;
  @Autowired private EmailNoLog emailNoLog;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private ProcessadorDeImagem processador;

  private final List<UUID> imagens = new ArrayList<>();

  @AfterEach
  void limparImagens() {
    for (UUID id : imagens) {
      armazem.apagar("abuso", id);
    }
    imagens.clear();
  }

  @Test
  void centralDeSegurancaContasIndisponiveisERecursoPassamNoAxe(Participantes participantes) {
    TerracoPagina anonimo = participantes.novo().abrir(raiz() + "seguranca");
    assertThat(
            anonimo
                .page()
                .getByRole(
                    AriaRole.HEADING,
                    new Page.GetByRoleOptions().setName("Central de segurança").setLevel(1)))
        .isVisible();
    assertSemViolacoes(anonimo.page(), "central-de-seguranca");

    ContaDeTeste suspensa = contas.criar(EstadoConta.SUSPENSA, NASCIMENTO);
    TerracoPagina pagSuspensa =
        Contas.comConta(participantes.novo(), suspensa, raiz()).abrir(raiz() + "conta");
    assertThat(
            pagSuspensa
                .page()
                .getByRole(
                    AriaRole.HEADING,
                    new Page.GetByRoleOptions().setName("Conta indisponível").setLevel(1)))
        .isVisible();
    assertSemViolacoes(pagSuspensa.page(), "conta-suspensa");

    ContaDeTeste admin = contas.criarAdmin("mod1@real.example", "Mod");
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste banida = contas.criar("Bruno", NASCIMENTO);
    TerracoPagina pagBanida =
        Contas.comConta(participantes.novo(), banida, raiz()).abrir(raiz() + "conta");
    assertThat(
            pagBanida
                .page()
                .getByRole(
                    AriaRole.HEADING,
                    new Page.GetByRoleOptions().setName("Minha conta").setLevel(1)))
        .isVisible();

    UUID denunciaId = inserirDenuncia(ana.id(), banida.id(), "SPAM_OU_GOLPE");
    aguardarStreamConectado(banida.id());
    moderacao.confirmarDenuncia(admin.id(), denunciaId, "Banimento para Axe");
    despachante.despacharAgora();

    MensagemDeEmail aviso =
        emailNoLog.ultimaPara(banida.id().valor() + "@teste.duora.invalid").orElseThrow();
    Matcher matcher = LINK_RECURSO.matcher(aviso.texto());
    assertThat(matcher.find()).isTrue();

    assertThat(
            pagBanida
                .page()
                .getByRole(
                    AriaRole.HEADING,
                    new Page.GetByRoleOptions().setName("Conta indisponível").setLevel(1)))
        .isVisible();
    assertSemViolacoes(pagBanida.page(), "conta-banida");

    TerracoPagina pagRecurso = participantes.novo().abrir(raiz() + "recurso#t=" + matcher.group(1));
    assertThat(
            pagRecurso
                .page()
                .getByRole(
                    AriaRole.HEADING,
                    new Page.GetByRoleOptions().setName("Pedir revisão").setLevel(1)))
        .isVisible();
    assertSemViolacoes(pagRecurso.page(), "pedir-revisao");
  }

  @Test
  void todasAsTelasAdminPassamNoAxeDesktopECelularSemOverflow(Participantes participantes)
      throws Exception {
    ContaDeTeste admin = contas.criarAdmin("mod2@real.example", "Moderador");
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bruno = contas.criar("Bruno", NASCIMENTO);
    UUID denunciaId = inserirDenuncia(ana.id(), bruno.id(), "ASSEDIO");

    UUID imagemId = UUID.randomUUID();
    imagens.add(imagemId);
    try (ImagemProcessada proc =
        processador.processar(
            new ByteArrayInputStream(FotosDeTeste.fixture(FotosDeTeste.RETRATO)))) {
      armazem.guardar("abuso", imagemId, proc);
    }
    UUID casoId = UUID.randomUUID();
    jdbc.sql(
            """
            insert into caso_abuso_infantil (id, imagem_id, origem, criado_em, criado_por)
            values (:id, :imagem, 'ADMIN', :agora, :admin)
            """)
        .param("id", casoId)
        .param("imagem", imagemId)
        .param("agora", Instant.now().atOffset(ZoneOffset.UTC))
        .param("admin", admin.id().valor())
        .update();

    AdminPagina desktop =
        AdminPagina.de(Contas.comConta(participantes.novo(), admin, raiz()))
            .abrir(raiz() + "admin");
    assertThat(desktop.titulo("Resumo da moderação")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-resumo");

    desktop.abrir(raiz() + "admin/denuncias");
    assertThat(desktop.titulo("Fila de denúncias")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-denuncias");

    desktop.abrir(raiz() + "admin/denuncias/" + denunciaId);
    assertThat(desktop.titulo("Análise da denúncia")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-denuncia-detalhe");

    desktop.abrir(raiz() + "admin/fotos");
    assertThat(desktop.titulo("Fila de fotos")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-fotos");

    desktop.abrir(raiz() + "admin/denuncias-publicas");
    assertThat(desktop.titulo("Denúncias públicas")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-denuncias-publicas");

    desktop.abrir(raiz() + "admin/recursos");
    assertThat(desktop.titulo("Recursos de revisão")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-recursos");

    desktop.abrir(raiz() + "admin/casos");
    assertThat(desktop.titulo("Casos de abuso infantil")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-casos");

    desktop.abrir(raiz() + "admin/casos/" + casoId);
    assertThat(desktop.titulo("Caso de abuso infantil")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-caso-detalhe");

    desktop.abrir(raiz() + "admin/auditoria");
    assertThat(desktop.titulo("Trilha de auditoria")).isVisible();
    assertSemViolacoes(desktop.page(), "admin-auditoria");

    // Conferência mobile (390×844) sem rolagem horizontal e com WCAG 2.2 AA limpo.
    AdminPagina celular =
        AdminPagina.de(Contas.comConta(participantes.novoCelular(), admin, raiz()));
    for (String rota : List.of("admin", "admin/denuncias", "admin/auditoria", "seguranca")) {
      celular.abrir(raiz() + rota);
      assertThat(celular.page().locator("h1")).isVisible();
      String excesso =
          (String)
              celular
                  .page()
                  .evaluate(
                      """
                      () => {
                        const raiz = document.documentElement;
                        return raiz.scrollWidth <= raiz.clientWidth
                            ? "" : `scrollWidth ${raiz.scrollWidth} > clientWidth ${raiz.clientWidth}`;
                      }
                      """);
      assertThat(excesso).as("overflow horizontal em %s", rota).isEmpty();
      assertSemViolacoes(celular.page(), "mobile-" + rota.replace('/', '-'));
    }
  }

  private UUID inserirDenuncia(ContaId denunciante, ContaId denunciado, String motivo) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into denuncia (
                id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                situacao, criada_em
            )
            values (:id, 'PESSOA', :denunciante, :denunciado, :motivo, 'ENCONTRO', :ref,
                'PENDENTE', :agora)
            """)
        .param("id", id)
        .param("denunciante", denunciante.valor())
        .param("denunciado", denunciado.valor())
        .param("motivo", motivo)
        .param("ref", UUID.randomUUID().toString())
        .param("agora", Instant.now().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }

  private void aguardarStreamConectado(ContaId conta) {
    Instant limite = Instant.now().plusSeconds(5);
    while (!canalDeEventos.conectada(conta) && Instant.now().isBefore(limite)) {
      try {
        Thread.sleep(50);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
    assertThat(canalDeEventos.conectada(conta)).as("stream SSE conectado antes do ban").isTrue();
  }
}
