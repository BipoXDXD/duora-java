package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.moderacao.Moderacao;
import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.notificacao.infra.EmailNoLog;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/**
 * Fluxo ponta a ponta do recurso único de banimento: envio por {@code /recurso#t=...} com limpeza
 * do hash, bloqueio pela trava de 24 h em {@code /admin/recursos} e reversão do banimento que
 * reativa a conta.
 */
@TestPropertySource(
    properties = {"duora.admin.emails=mod@real.example", "duora.admin.sessao-maxima=PT12H"})
class RecursoIT extends ContaE2eBase {

  private static final Pattern LINK_RECURSO = Pattern.compile("/recurso#t=([A-Za-z0-9_-]+)");
  private static final LocalDate NASCIMENTO = LocalDate.of(1992, 4, 15);

  @Autowired private ContasDeTeste contas;
  @Autowired private Moderacao moderacao;
  @Autowired private JdbcClient jdbc;
  @Autowired private DespachanteDaOutbox despachante;
  @Autowired private EmailNoLog emailNoLog;

  @Test
  void pessoaBanidaPedeRevisaoEAdminReverteAposCarenciaDe24Horas(Participantes participantes) {
    ContaDeTeste admin = contas.criarAdmin("mod@real.example", "Moderador");
    ContaDeTeste denunciante = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste banida = contas.criar("Bruno", NASCIMENTO);
    UUID denunciaId = inserirDenunciaPendente(denunciante.id(), banida.id());

    moderacao.confirmarDenuncia(admin.id(), denunciaId, "Banimento para teste de recurso");
    despachante.despacharAgora();

    String emailBanida = banida.id().valor() + "@teste.duora.invalid";
    MensagemDeEmail aviso = emailNoLog.ultimaPara(emailBanida).orElseThrow();
    Matcher matcher = LINK_RECURSO.matcher(aviso.texto());
    assertThat(matcher.find()).as("link de recurso presente no e-mail").isTrue();
    String urlRecurso = raiz() + "recurso#t=" + matcher.group(1);

    TerracoPagina paginaBanida = participantes.novo().abrir(urlRecurso);
    Page pageBanida = paginaBanida.page();
    assertThat(
            pageBanida.getByRole(
                AriaRole.HEADING, new Page.GetByRoleOptions().setName("Pedir revisão").setLevel(1)))
        .isVisible();
    assertThat(pageBanida).hasURL(raiz() + "recurso");

    pageBanida
        .getByLabel("Seu pedido de revisão", new Page.GetByLabelOptions().setExact(true))
        .fill("Houve um mal-entendido na conversa e peço revisão.");
    pageBanida
        .getByRole(
            AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Enviar pedido").setExact(true))
        .click();

    assertThat(
            pageBanida
                .getByRole(AriaRole.STATUS)
                .filter(new Locator.FilterOptions().setHasText("Recebemos seu pedido")))
        .isVisible();

    AdminPagina painel =
        AdminPagina.de(Contas.comConta(participantes.novo(), admin, raiz()))
            .abrir(raiz() + "admin/recursos");
    assertThat(painel.titulo("Recursos de revisão")).isVisible();
    assertThat(painel.page().locator("body"))
        .containsText("Houve um mal-entendido na conversa e peço revisão.");

    // Dentro de 24 h da submissão, ambos os botões de decisão permanecem desabilitados.
    assertThat(painel.botao("Reverter banimento")).hasAttribute("aria-disabled", "true");
    assertThat(painel.botao("Manter banimento")).hasAttribute("aria-disabled", "true");

    // Retroage banida_em no banco para liberar o prazo (o back e o cliente comparam banidaEm + 24
    // h).
    jdbc.sql("update banimento set banida_em = banida_em - interval '25 hours'").update();
    painel.botao("Atualizar").click();

    assertThat(painel.botao("Reverter banimento")).not().hasAttribute("aria-disabled", "true");
    painel.botao("Reverter banimento").click();
    painel.confirmarNoDialogo("Reverter banimento", "Reverter banimento", "Revisão procedente");

    assertThat(painel.page().getByRole(AriaRole.STATUS))
        .containsText("Banimento de Bruno revertido e conta reativada.");

    // Conta volta a ficar ATIVA no banco após reversão.
    String estado =
        jdbc.sql("select estado from conta where id = :id")
            .param("id", banida.id().valor())
            .query(String.class)
            .single();
    assertThat(estado).isEqualTo("ATIVA");
  }

  private UUID inserirDenunciaPendente(ContaId denunciante, ContaId denunciado) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into denuncia (
                id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                situacao, criada_em
            )
            values (:id, 'PESSOA', :denunciante, :denunciado, 'ASSEDIO', 'ENCONTRO', :ref,
                'PENDENTE', :agora)
            """)
        .param("id", id)
        .param("denunciante", denunciante.valor())
        .param("denunciado", denunciado.valor())
        .param("ref", UUID.randomUUID().toString())
        .param("agora", Instant.now().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }
}
