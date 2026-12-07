package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.chat.dominio.ImagemDoEncontro;
import bipotheking.net.duora.chat.dominio.MensagemDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeImagensDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeMensagensDoEncontro;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.texto.SegmentoVisao;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(EncontrosDeTeste.class)
class ConteudoDenunciadoDoEncontroTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste pares;
  @Autowired private RepositorioDeMensagensDoEncontro mensagens;
  @Autowired private RepositorioDeImagensDoEncontro imagens;
  @Autowired private ConteudoDenunciadoDoEncontro conteudo;

  @Test
  void itemDeOutroAutorEIndisponivel() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID encontroId = UUID.fromString(pares.parear(ana, bia));

    MensagemDoEncontro msgDeAna =
        mensagens.gravarTexto(
            UUID.randomUUID(), encontroId, ana.id(), "mensagem da denunciante", relogio.instant());

    ConteudoParaRevisao capturado =
        conteudo.capturar(
            new ContextoDenuncia(
                TipoDeContextoDenuncia.MENSAGEM_ENCONTRO, msgDeAna.id().toString()),
            bia.id());

    assertThat(capturado.disponivel()).isFalse();
    assertThat(capturado.itens()).isEmpty();
  }

  @Test
  void encontroInteiroTrazSoAs20UltimasDoDenunciado() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID encontroId = UUID.fromString(pares.parear(ana, bia));

    List<UUID> ultimasBia = new ArrayList<>();
    for (int i = 1; i <= 25; i++) {
      relogio.avancar(Duration.ofSeconds(1));
      MensagemDoEncontro m =
          mensagens.gravarTexto(
              UUID.randomUUID(), encontroId, bia.id(), "bia-" + i, relogio.instant());
      ultimasBia.add(m.id());
    }
    for (int i = 1; i <= 10; i++) {
      relogio.avancar(Duration.ofSeconds(1));
      mensagens.gravarTexto(
          UUID.randomUUID(), encontroId, ana.id(), "ana-canario-" + i, relogio.instant());
    }

    ConteudoParaRevisao capturado =
        conteudo.capturar(
            new ContextoDenuncia(TipoDeContextoDenuncia.ENCONTRO, encontroId.toString()), bia.id());

    assertThat(capturado.disponivel()).isTrue();
    assertThat(capturado.contexto()).isEqualTo("Encontro");
    assertThat(capturado.cenario())
        .get()
        .isIn("Terraço das Estrelas Cadentes", "Pôr do Sol na Praia");
    assertThat(capturado.itens()).hasSize(20);
    // Da mais nova (bia-25) para a mais antiga das 20 últimas (bia-6).
    assertThat(capturado.itens())
        .extracting(ItemRevisado::id)
        .containsExactlyElementsOf(ultimasBia.subList(5, 25).reversed());
    assertThat(capturado.itens())
        .flatExtracting(ItemRevisado::segmentos)
        .extracting(SegmentoVisao::texto)
        .noneMatch(t -> t.contains("ana-canario"));
  }

  @Test
  void linkVemSegmentadoComHostReal() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID encontroId = UUID.fromString(pares.parear(ana, bia));

    MensagemDoEncontro msg =
        mensagens.gravarTexto(
            UUID.randomUUID(),
            encontroId,
            bia.id(),
            "acesse https://GOLPE.example/x e ignore https://banco.com@golpe.example/x",
            relogio.instant());

    ConteudoParaRevisao capturado =
        conteudo.capturar(
            new ContextoDenuncia(TipoDeContextoDenuncia.MENSAGEM_ENCONTRO, msg.id().toString()),
            bia.id());

    assertThat(capturado.disponivel()).isTrue();
    assertThat(capturado.itens()).hasSize(1);
    List<SegmentoVisao> segmentos = capturado.itens().getFirst().segmentos();
    assertThat(segmentos)
        .filteredOn(s -> "LINK".equals(s.tipo()))
        .extracting(SegmentoVisao::dominio)
        .containsExactly("golpe.example");
  }

  @Test
  void imagemDenunciadaTrazImagemId() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID encontroId = UUID.fromString(pares.parear(ana, bia));
    UUID imagemId = UUID.randomUUID();
    imagens.gravar(
        new ImagemDoEncontro(imagemId, encontroId, bia.id(), 640, 480, relogio.instant()));

    ConteudoParaRevisao capturado =
        conteudo.capturar(
            new ContextoDenuncia(TipoDeContextoDenuncia.IMAGEM_ENCONTRO, imagemId.toString()),
            bia.id());

    assertThat(capturado.disponivel()).isTrue();
    assertThat(capturado.contexto()).isEqualTo("Imagem no encontro");
    assertThat(capturado.itens()).hasSize(1);
    assertThat(capturado.itens().getFirst().tipo()).isEqualTo("IMAGEM");
    assertThat(capturado.itens().getFirst().imagemId()).contains(imagemId);
  }
}
