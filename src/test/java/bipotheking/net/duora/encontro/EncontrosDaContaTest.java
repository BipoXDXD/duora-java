package bipotheking.net.duora.encontro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.web.RelogioDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Exercita a fachada e o motor reais com a porta de armazenamento explícita dos testes. */
class EncontrosDaContaTest {
  private final RelogioDeTeste relogio = new RelogioDeTeste(Instant.parse("2026-12-01T12:00:00Z"));
  private final Encontros encontros = FixtureDeSalas.criar(relogio, LimitesSala.PADRAO);
  private final ContaId ana = new ContaId(UUID.fromString("00000000-0000-0000-0000-000000000001"));
  private final ContaId bia = new ContaId(UUID.fromString("00000000-0000-0000-0000-000000000002"));
  private final ContaId carla =
      new ContaId(UUID.fromString("00000000-0000-0000-0000-000000000003"));

  @Test
  void consultaDoParMaterializaBReservadoSemReivindicarCookie() {
    String id = abrir();

    Visao b = encontros.consultar(bia).orElseThrow();
    Visao a = encontros.consultar(ana).orElseThrow();

    assertThat(b.encontroId()).isEqualTo(id);
    assertThat(b.voce()).isEqualTo(new Visao.Voce(Assento.B, "Bia"));
    assertThat(b.fase()).isEqualTo("MONTANDO");
    assertThat(b.parceiro().nome()).isEqualTo("Ana");
    assertThat(a.parceiro().nome()).isEqualTo("Bia");
    assertThat(encontros.presente(id, ana)).isTrue();
    assertThat(encontros.presente(id, bia)).isTrue();
  }

  @Test
  void consultaDaContaNaoTrocaOsResumosPersistidos() {
    // A porta de memória dá acesso ao snapshot, sem transformar um segredo em credencial de teste.
    var ambiente = FixtureDeSalas.ambiente(relogio, LimitesSala.PADRAO);
    var armazenamento = ambiente.repositorio();
    Encontros registro = ambiente.salas();
    String id =
        registro.criarPareada(ana, Apelido.de("Ana"), bia, Apelido.de("Bia"), Terraco.CENARIO);
    var antes = armazenamento.porId(id).orElseThrow().conteudo();
    String resumoA = antes.participantes().get(Assento.A).resumoToken();
    String resumoB = antes.reservado().resumoToken();

    registro.consultar(ana).orElseThrow();
    registro.consultar(bia).orElseThrow();
    registro.consultar(bia).orElseThrow();

    var depois = armazenamento.porId(id).orElseThrow();
    assertThat(depois.conteudo().participantes().get(Assento.A).resumoToken()).isEqualTo(resumoA);
    assertThat(depois.conteudo().participantes().get(Assento.B).resumoToken()).isEqualTo(resumoB);
    assertThat(depois.assentosEmitidos())
        .containsEntry(Assento.A, resumoA)
        .containsEntry(Assento.B, resumoB);
  }

  @Test
  void contaSemEncontroNaoRecebeVisaoDeOutraPessoa() {
    String id = abrir();

    assertThat(encontros.consultar(carla)).isEmpty();
    assertThat(encontros.presente(id, carla)).isFalse();
    assertThat(encontros.presente(id, ana)).isFalse();
  }

  @Test
  void mutacaoDeTerceiroRecusaAntesDeValidarPeca() {
    abrir();

    assertThatThrownBy(() -> encontros.colocar(carla, "inexistente", "inexistente", 0L))
        .isInstanceOfSatisfying(
            ErroDeNegocio.class,
            erro -> assertThat(erro.codigo()).isEqualTo(CodigoEncontro.FORA_DE_ENCONTRO));
  }

  @Test
  void cookieDeContaNaoAbreOCaminhoAnonimoMesmoAntesDoLogout() {
    String id = abrir();
    Encontros.Entrada legado = encontros.reivindicar(id, ana);

    assertThatThrownBy(() -> encontros.consultar(java.util.Optional.of(legado.token())))
        .isInstanceOfSatisfying(
            ErroApi.class, erro -> assertThat(erro.codigo()).isEqualTo(Codigo.SALA_INEXISTENTE));
    assertThat(encontros.consultar(ana).orElseThrow().encontroId()).isEqualTo(id);
  }

  @Test
  void primeiraMutacaoTambemMaterializaB() {
    String id = abrir();

    Visao b = encontros.tocarAbertura(bia);

    assertThat(b.voce().assento()).isEqualTo(Assento.B);
    assertThat(b.fase()).isEqualTo("MONTANDO");
    assertThat(encontros.presente(id, bia)).isTrue();
  }

  @Test
  void sairEncerraOParERepetirNaoCriaNovoEstado() {
    abrir();

    encontros.sair(ana);
    encontros.sair(ana);

    assertThat(encontros.consultar(ana)).isEmpty();
    assertThat(encontros.consultar(bia)).isEmpty();
    assertThat(encontros.total()).isEqualTo(1);
  }

  @Test
  void saidaDeTerceiroNaoEncerraOPar() {
    String id = abrir();

    encontros.sair(carla);

    assertThat(encontros.salaAtivaDe(ana)).contains(id);
    assertThat(encontros.salaAtivaDe(bia)).contains(id);
  }

  @Test
  void consultaVencidaRedigeEstadoELiberaProjecaoAtiva() {
    var ambiente = FixtureDeSalas.ambiente(relogio, LimitesSala.PADRAO);
    String id =
        ambiente
            .salas()
            .criarPareada(ana, Apelido.de("Ana"), bia, Apelido.de("Bia"), Terraco.CENARIO);
    relogio.avancar(Duration.ofMinutes(31));

    assertThat(ambiente.salas().consultar(ana)).isEmpty();

    var encerrado = ambiente.repositorio().porId(id).orElseThrow();
    assertThat(encerrado.conteudo()).isNull();
    assertThat(encerrado.motivo()).isEqualTo("EXPIROU");
  }

  private String abrir() {
    return encontros.criarPareada(ana, Apelido.de("Ana"), bia, Apelido.de("Bia"), Terraco.CENARIO);
  }
}
