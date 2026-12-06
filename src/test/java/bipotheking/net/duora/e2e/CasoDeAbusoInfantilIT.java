package bipotheking.net.duora.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.e2e.NavegadorExtension.Participantes;
import bipotheking.net.duora.perfil.FotosDeTeste;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.ImagemProcessada;
import bipotheking.net.duora.web.ProcessadorDeImagem;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/**
 * Fluxo ponta a ponta de caso manual de abuso infantil (P0): abrir caso a partir de uma denúncia
 * com imagem, visualizar imagem auditando {@code MATERIAL_VISTO}, consultar pacote de metadados,
 * exigir protocolo antes de apagar o material preservado e remover em definitivo após protocolo.
 */
@TestPropertySource(
    properties = {"duora.admin.emails=mod@real.example", "duora.admin.sessao-maxima=PT12H"})
class CasoDeAbusoInfantilIT extends ContaE2eBase {

  private static final LocalDate NASCIMENTO = LocalDate.of(1993, 6, 20);

  @Autowired private ContasDeTeste contas;
  @Autowired private JdbcClient jdbc;
  @Autowired private ArmazemDeImagens armazem;
  @Autowired private ProcessadorDeImagem processador;

  private final List<UUID> imagens = new ArrayList<>();

  @AfterEach
  void limparImagens() {
    for (UUID id : imagens) {
      armazem.apagar("encontro", id);
      armazem.apagar("abuso", id);
    }
    imagens.clear();
  }

  @Test
  void fluxoCompletoDeCasoManualDeAbusoInfantil(Participantes participantes) throws Exception {
    ContaDeTeste admin = contas.criarAdmin("mod@real.example", "Moderador");
    ContaDeTeste denunciante = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste suspeita = contas.criar("Suspeita", NASCIMENTO);

    UUID encontroId = UUID.randomUUID();
    UUID imagemId = UUID.randomUUID();
    imagens.add(imagemId);
    Instant agora = Instant.now();

    jdbc.sql(
            "insert into encontro (id, origem, cenario_id, versao, estado, aberto_em, encerrado_em, motivo)"
                + " values (:id, 'PUBLICO', 'terraco', 0, '{}'::jsonb, :em, :em, 'SAIU')")
        .param("id", encontroId)
        .param("em", agora.atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into imagem_encontro (id, encontro_id, autor, largura, altura, criada_em)
            values (:id, :encontro, :autor, 800, 1200, :em)
            """)
        .param("id", imagemId)
        .param("encontro", encontroId)
        .param("autor", suspeita.id().valor())
        .param("em", agora.atOffset(ZoneOffset.UTC))
        .update();
    try (ImagemProcessada proc =
        processador.processar(
            new ByteArrayInputStream(FotosDeTeste.fixture(FotosDeTeste.RETRATO)))) {
      armazem.guardar("encontro", imagemId, proc);
    }

    UUID denunciaId =
        inserirDenunciaComImagem(denunciante.id(), suspeita.id(), encontroId, imagemId, agora);

    AdminPagina painel =
        AdminPagina.de(Contas.comConta(participantes.novo(), admin, raiz()))
            .abrir(raiz() + "admin/denuncias/" + denunciaId);
    assertThat(painel.titulo("Análise da denúncia")).isVisible();

    painel.botao("Suspeita de abuso infantil").click();
    painel.confirmarNoDialogo("Abrir caso de abuso infantil", "Abrir caso P0", null);

    assertThat(painel.page()).hasURL(Pattern.compile("/admin/casos/[0-9a-f-]+$"));
    assertThat(painel.titulo("Caso de abuso infantil")).isVisible();

    // Antes do protocolo, o descarte permanece bloqueado.
    assertThat(painel.botao("Apagar material")).isDisabled();

    // Abrir visualização audita MATERIAL_VISTO.
    painel.botao("Ver imagem").click();
    Locator img =
        painel
            .page()
            .getByRole(
                AriaRole.IMG,
                new Page.GetByRoleOptions().setName("Material preservado para reporte oficial"));
    assertThat(img).isVisible();
    painel
        .page()
        .waitForFunction(
            "() => { const img = document.querySelector('img[alt=\"Material preservado para reporte oficial\"]');"
                + " return Boolean(img && img.complete && img.naturalWidth > 0); }");

    long leituras =
        jdbc.sql("select count(*) from acao_admin where tipo = 'MATERIAL_VISTO'")
            .query(Long.class)
            .single();
    assertThat(leituras).isGreaterThanOrEqualTo(1L);

    painel.botao("Obter pacote de metadados").click();
    assertThat(painel.page().locator("pre")).containsText(imagemId.toString());

    painel
        .page()
        .getByLabel("Protocolo da denúncia", new Page.GetByLabelOptions().setExact(true))
        .fill("PF-2026-999001");
    painel.botao("Registrar reporte").click();
    assertThat(painel.page().locator("body")).containsText("PF-2026-999001");

    assertThat(painel.botao("Apagar material")).isEnabled();
    painel.botao("Apagar material").click();
    painel.confirmarNoDialogo("Apagar material preservado", "Apagar material", null);

    assertThat(painel.page().getByRole(AriaRole.STATUS))
        .containsText("Material preservado apagado permanentemente.");
    assertThat(painel.page().locator("body")).containsText("O material preservado já foi apagado.");
  }

  private UUID inserirDenunciaComImagem(
      ContaId denunciante, ContaId denunciado, UUID encontroId, UUID imagemId, Instant agora) {
    UUID denunciaId = UUID.randomUUID();
    jdbc.sql(
            """
            insert into denuncia (
                id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                situacao, criada_em
            )
            values (:id, 'PESSOA', :denunciante, :denunciado, 'PARECE_MENOR', 'ENCONTRO', :ref,
                'PENDENTE', :agora)
            """)
        .param("id", denunciaId)
        .param("denunciante", denunciante.valor())
        .param("denunciado", denunciado.valor())
        .param("ref", encontroId.toString())
        .param("agora", agora.atOffset(ZoneOffset.UTC))
        .update();
    String itensJson =
        "[{\"id\":\""
            + UUID.randomUUID()
            + "\",\"tipo\":\"IMAGEM\",\"segmentos\":[],\"imagemId\":\""
            + imagemId
            + "\",\"criadoEm\":\""
            + agora
            + "\"}]";
    jdbc.sql(
            """
            insert into evidencia_denuncia (denuncia_id, disponivel, contexto, cenario, itens, capturada_em)
            values (:id, true, 'ENCONTRO', 'terraco', cast(:itens as jsonb), :agora)
            """)
        .param("id", denunciaId)
        .param("itens", itensJson)
        .param("agora", agora.atOffset(ZoneOffset.UTC))
        .update();
    return denunciaId;
  }
}
