package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.notificacao.infra.EmailNoLog;
import bipotheking.net.duora.perfil.PerfisDeTeste;
import bipotheking.net.duora.sala.Fila;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Jornada administrativa ponta a ponta: acesso negado para não-admin, confirmação de denúncia de
 * encontro com nota interna restrita à auditoria, queda de sessão/indisponibilidade da pessoa
 * banida sem vazar a nota interna no e-mail nem na tela, e resolução de denúncia pública.
 */
@TestPropertySource(
    properties = {
      "duora.admin.emails=mod1@real.example,mod2@real.example",
      "duora.admin.sessao-maxima=PT12H"
    })
class ModeracaoIT extends ContaE2eBase {

  private static final String NOTA_INTERNA_SECRETA = "Evidência interna sigilosa 9812";

  @Autowired private ContasDeTeste contas;
  @Autowired private PerfisDeTeste perfis;
  @Autowired private Fila fila;
  @Autowired private CanalDeEventos canalDeEventos;
  @Autowired private DespachanteDaOutbox despachante;
  @Autowired private EmailNoLog emailNoLog;

  private final List<ContaId> criadas = new ArrayList<>();

  @AfterEach
  void limpar() {
    criadas.forEach(fila::desistir);
  }

  @Test
  void naoAdminVeAcessoRestritoSemVazarFilas(Participantes participantes) {
    ContaDeTeste comum = contas.criar("Comum", java.time.LocalDate.of(1992, 3, 10));
    criadas.add(comum.id());

    AdminPagina painel =
        AdminPagina.de(Contas.comConta(participantes.novo(), comum, raiz()))
            .abrir(raiz() + "admin");

    assertThat(painel.titulo("Acesso restrito")).isVisible();
    assertThat(painel.page().locator("body")).not().containsText("Resumo da moderação");
  }

  @Test
  void adminAnalisaDenunciaConfirmaBanimentoSemVazarNotaEVeNaAuditoria(
      Participantes participantes) {
    ContaDeTeste contaAna = criarConta("Ana");
    ContaDeTeste contaBruno = criarConta("Bruno");
    ContaDeTeste admin = contas.criarAdmin("mod1@real.example", "Moderador");
    criadas.add(admin.id());

    TerracoPagina terracoAna = comConta(participantes, contaAna);
    TerracoPagina terracoBruno = comConta(participantes, contaBruno);

    AtomicInteger streamsBruno = new AtomicInteger();
    terracoBruno
        .page()
        .onResponse(resposta -> {
          if (resposta.url().contains("/api/eventos") && resposta.status() == 200) {
            streamsBruno.incrementAndGet();
          }
        });

    String linkConvite =
        EncontrarPagina.de(terracoAna).abrir(raiz()).criarConvite("Terraço das Estrelas Cadentes");
    EncontrarPagina.de(terracoBruno).abrirConvite(linkConvite).entrarNoEncontro();
    EncontroPagina ana = EncontroPagina.de(terracoAna);
    EncontroPagina bruno = EncontroPagina.de(terracoBruno);
    assertThat(terracoAna.parceiro("Bruno")).isVisible();
    assertThat(terracoBruno.parceiro("Ana")).isVisible();

    bruno.enviarMensagem("Mensagem ofensiva para análise");
    int antesDecisao = streamsBruno.get();
    ana.denunciar("Assédio ou ofensa", "Ofensa durante o encontro");
    assertThat(ana.page()).hasURL(raiz() + "encontrar?aviso=denuncia");
    assertThat(bruno.tituloDecisao()).isVisible();
    Instant limiteStream = Instant.now().plusSeconds(5);
    while (streamsBruno.get() <= antesDecisao && Instant.now().isBefore(limiteStream)) {
      terracoBruno.page().waitForTimeout(50);
    }
    assertThat(streamsBruno.get())
        .as("EventSource da tela de decisão conectado")
        .isGreaterThan(antesDecisao);

    AdminPagina painel =
        AdminPagina.de(Contas.comConta(participantes.novo(), admin, raiz()))
            .abrir(raiz() + "admin");
    assertThat(painel.titulo("Resumo da moderação")).isVisible();

    painel.irPara("Denúncias");
    assertThat(painel.titulo("Fila de denúncias")).isVisible();
    assertThat(painel.page().locator("body")).containsText("Bruno");

    painel
        .page()
        .getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Analisar").setExact(true))
        .first()
        .click();
    assertThat(painel.titulo("Análise da denúncia")).isVisible();
    assertThat(painel.page().locator("body")).containsText("Mensagem ofensiva para análise");

    painel.botao("Confirmar e banir").click();
    aguardarStreamConectado(contaBruno.id());
    painel.confirmarNoDialogo(
        "Confirmar denúncia e banir", "Confirmar e banir", NOTA_INTERNA_SECRETA);
    assertThat(painel.page().getByRole(AriaRole.STATUS))
        .containsText("Denúncia confirmada. Bruno teve a conta banida.");

    despachante.despacharAgora();
    String emailBruno = contaBruno.id().valor() + "@teste.duora.invalid";
    MensagemDeEmail aviso = emailNoLog.ultimaPara(emailBruno).orElseThrow();
    assertThat(aviso.texto()).contains("/recurso#t=");
    assertThat(aviso.texto()).doesNotContain(NOTA_INTERNA_SECRETA);
    assertThat(aviso.html()).doesNotContain(NOTA_INTERNA_SECRETA);

    // Sessão ativa de Bruno em /encontros/{id}/decisao recebe o SSE moderacao.conta e redireciona
    // para /conta/indisponivel sem vazar a nota interna.
    assertThat(bruno.page()).hasURL(raiz() + "conta/indisponivel");
    assertThat(
            bruno
                .page()
                .getByRole(
                    AriaRole.HEADING,
                    new Page.GetByRoleOptions().setName("Conta indisponível").setLevel(1)))
        .isVisible();
    assertThat(bruno.page().locator("body")).containsText("Sua conta foi encerrada");
    assertThat(bruno.page().locator("body")).not().containsText(NOTA_INTERNA_SECRETA);

    painel.irPara("Auditoria");
    assertThat(painel.titulo("Trilha de auditoria")).isVisible();
    assertThat(painel.page().locator("body")).containsText(NOTA_INTERNA_SECRETA);
  }

  @Test
  void adminResolveDenunciaPublica(Participantes participantes) {
    TerracoPagina anonimo = participantes.novo();
    TurnstileFalso.instalar(anonimo.page());
    ContaPagina.de(anonimo).abrir(raiz() + "denunciar");
    anonimo
        .page()
        .getByRole(AriaRole.RADIO, new Page.GetByRoleOptions().setName("Golpe").setExact(true))
        .check();
    anonimo
        .page()
        .getByLabel("Conte o que aconteceu", new Page.GetByLabelOptions().setExact(true))
        .fill("Tentativa de golpe financeiro denunciada pelo canal aberto.");
    Locator enviar =
        anonimo
            .page()
            .getByRole(
                AriaRole.BUTTON,
                new Page.GetByRoleOptions().setName("Enviar denúncia").setExact(true));
    assertThat(enviar).not().hasAttribute("aria-disabled", "true");
    enviar.click();
    assertThat(
            anonimo
                .page()
                .getByRole(AriaRole.STATUS)
                .filter(
                    new Locator.FilterOptions()
                        .setHasText(Pattern.compile("^Recebemos sua denúncia\\."))))
        .isVisible();

    ContaDeTeste admin = contas.criarAdmin("mod2@real.example", "Moderador");
    criadas.add(admin.id());
    AdminPagina painel =
        AdminPagina.de(Contas.comConta(participantes.novo(), admin, raiz()))
            .abrir(raiz() + "admin/denuncias-publicas");
    assertThat(painel.titulo("Denúncias públicas")).isVisible();
    assertThat(painel.page().locator("body")).containsText("Tentativa de golpe financeiro");

    painel.botao("Resolver").click();
    painel.confirmarNoDialogo("Resolver denúncia pública", "Resolver", "Analisado em lote");
    assertThat(painel.page().getByRole(AriaRole.STATUS))
        .containsText("Denúncia pública marcada como resolvida.");
    assertThat(painel.page().locator("body"))
        .containsText("Nenhuma denúncia pública aguardando análise.");
  }

  private ContaDeTeste criarConta(String apelido) {
    ContaDeTeste conta = contas.criarAtiva();
    perfis.definir(conta.id(), apelido, FilaPublicaIT.SO_AMIZADE, Optional.empty());
    criadas.add(conta.id());
    return conta;
  }

  private TerracoPagina comConta(Participantes participantes, ContaDeTeste conta) {
    return Contas.comConta(participantes.novo(), conta, raiz());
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
