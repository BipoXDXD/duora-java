package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.moderacao.ConteudoParaRevisao;
import bipotheking.net.duora.moderacao.ContextoDenuncia;
import bipotheking.net.duora.moderacao.ItemRevisado;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.texto.SegmentoVisao;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ConteudoDenunciadoDaConexaoTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private ConteudoDenunciadoDaConexao conteudo;

  @Test
  void itemDeOutroAutorEIndisponivel() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID conexao = conectar(ana, bia);
    UUID msgDeAna = mensagem(conexao, ana, "mensagem da denunciante");

    ConteudoParaRevisao capturado =
        conteudo.capturar(
            new ContextoDenuncia(TipoDeContextoDenuncia.MENSAGEM_CONEXAO, msgDeAna.toString()),
            bia.id());

    assertThat(capturado.disponivel()).isFalse();
    assertThat(capturado.itens()).isEmpty();
  }

  @Test
  void conexaoInteiraTrazSoAs20UltimasDoDenunciado() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID conexao = conectar(ana, bia);

    List<UUID> ultimasBia = new ArrayList<>();
    for (int i = 1; i <= 25; i++) {
      relogio.avancar(Duration.ofSeconds(1));
      ultimasBia.add(mensagem(conexao, bia, "bia-" + i));
    }
    for (int i = 1; i <= 10; i++) {
      relogio.avancar(Duration.ofSeconds(1));
      mensagem(conexao, ana, "ana-canario-" + i);
    }

    ConteudoParaRevisao capturado =
        conteudo.capturar(
            new ContextoDenuncia(TipoDeContextoDenuncia.CONEXAO, conexao.toString()), bia.id());

    assertThat(capturado.disponivel()).isTrue();
    assertThat(capturado.contexto()).isEqualTo("Conversa");
    assertThat(capturado.itens()).hasSize(20);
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
    UUID conexao = conectar(ana, bia);
    UUID msg =
        mensagem(
            conexao,
            bia,
            "acesse https://GOLPE.example/x e ignore https://banco.com@golpe.example/x");

    ConteudoParaRevisao capturado =
        conteudo.capturar(
            new ContextoDenuncia(TipoDeContextoDenuncia.MENSAGEM_CONEXAO, msg.toString()),
            bia.id());

    assertThat(capturado.disponivel()).isTrue();
    assertThat(capturado.itens()).hasSize(1);
    assertThat(capturado.itens().getFirst().segmentos())
        .filteredOn(s -> "LINK".equals(s.tipo()))
        .extracting(SegmentoVisao::dominio)
        .containsExactly("golpe.example");
  }

  private UUID conectar(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a.id(), b.id());
    jdbc.sql("insert into conexao (id,conta_menor,conta_maior,criada_em) values (:id,:a,:b,:em)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }

  private UUID mensagem(UUID conexao, ContaDeTeste autor, String texto) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into mensagem_conexao (id,conexao_id,autor,tipo,texto,criada_em)
            values (:id,:conexao,:autor,'TEXTO',:texto,:em)
            """)
        .param("id", id)
        .param("conexao", conexao)
        .param("autor", autor.id().valor())
        .param("texto", texto)
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    return id;
  }
}
