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
import java.util.Map;
import java.util.Optional;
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
    var armazenamento = ambiente.encontros();
    Encontros registro = ambiente.salas();
    String id =
        registro.criarPareada(ana, Apelido.de("Ana"), bia, Apelido.de("Bia"), Terraco.CENARIO);
    var antes = armazenamento.porId(id).orElseThrow();

    registro.consultar(ana).orElseThrow();
    registro.consultar(bia).orElseThrow();
    registro.consultar(bia).orElseThrow();

    var depois = armazenamento.porId(id).orElseThrow();
    assertThat(depois.versao()).isEqualTo(antes.versao()).isZero();
    assertThat(depois.retrato()).isEqualTo(antes.retrato());
    assertThat(depois.encerradoEm()).isEmpty();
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
    assertThat(encontros.total()).isZero();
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
    ambiente.salas().consultar(ana).orElseThrow();
    ambiente.salas().consultar(bia).orElseThrow();
    relogio.avancar(Duration.ofMinutes(31));

    assertThat(ambiente.salas().consultar(ana)).isEmpty();

    var encerrado = ambiente.encontros().porId(id).orElseThrow();
    assertThat(encerrado.encerradoEm()).isPresent();
    assertThat(encerrado.motivo()).contains("TEMPO_ESGOTADO");
    assertThat(ambiente.encontros().ativoDe(ana)).isEmpty();
    assertThat(ambiente.encontros().ativoDe(bia)).isEmpty();
  }

  @Test
  void consultaPublicaAposSessentaSegundosSemParceiroCancelaENoBootTambem() {
    var ambiente = FixtureDeSalas.ambiente(relogio, LimitesSala.PADRAO);
    Encontros salas = ambiente.salas();
    String idConsulta =
        salas.criarPareada(ana, Apelido.de("Ana"), bia, Apelido.de("Bia"), Terraco.CENARIO);
    salas.consultar(ana).orElseThrow();
    relogio.avancar(Duration.ofSeconds(60));
    assertThat(salas.consultar(ana)).isPresent();

    relogio.avancar(Duration.ofNanos(1));
    assertThat(salas.consultar(ana)).isEmpty();
    var encerrado = ambiente.encontros().porId(idConsulta).orElseThrow();
    assertThat(encerrado.encerradoEm()).isPresent();
    assertThat(encerrado.motivo()).contains("CANCELADA");
    assertThat(ambiente.encontros().ativoDe(ana)).isEmpty();
    assertThat(ambiente.encontros().ativoDe(bia)).isEmpty();

    String idBoot =
        salas.criarPareada(ana, Apelido.de("Ana"), bia, Apelido.de("Bia"), Terraco.CENARIO);
    relogio.avancar(Duration.ofSeconds(61));
    assertThat(salas.carregarNoBoot()).isZero();
    assertThat(ambiente.encontros().porId(idBoot).orElseThrow().motivo()).contains("CANCELADA");
  }

  @Test
  void reconstrucaoDeEncontroEncerradoAceitaTodosOsMotivosSql() {
    var ambiente = FixtureDeSalas.ambiente(relogio, LimitesSala.PADRAO);
    Encontros salas = ambiente.salas();
    String id = salas.criarPareada(ana, Apelido.de("Ana"), bia, Apelido.de("Bia"), Terraco.CENARIO);
    salas.consultar(ana).orElseThrow();
    salas.consultar(bia).orElseThrow();
    salas.pedirEncerramento(ana);
    assertThat(salas.responderEncerramento(bia, true)).isEmpty();

    EncontroGravado encerrado = ambiente.encontros().porId(id).orElseThrow();
    assertThat(encerrado.motivo()).contains("ACORDO");

    for (String motivo :
        java.util.List.of(
            "ACORDO",
            "DENUNCIA",
            "BLOQUEIO",
            "SUSPENSAO",
            "TEMPO_ESGOTADO",
            "SAIU",
            "CONVITE_EXPIROU",
            "CANCELADA",
            "CANCELADO",
            "CONTA_EXCLUIDA",
            "EXPIROU")) {
      EncontroGravado registro =
          new EncontroGravado(
              encerrado.id(),
              encerrado.origem(),
              encerrado.cenarioId(),
              encerrado.conviteResumo(),
              encerrado.conviteValor(),
              encerrado.versao(),
              encerrado.retrato(),
              encerrado.abertoEm(),
              encerrado.terminaEm(),
              encerrado.encerradoEm(),
              Optional.of(motivo));
      Encontro reconstruido =
          Encontro.gravado(
              registro,
              Terraco.CENARIO,
              relogio,
              LimitesSala.PADRAO,
              LimitesDoEncontro.PADRAO,
              Optional.empty(),
              Map.of(),
              null);
      assertThat(reconstruido.consultarSomenteLeitura(ana)).isEmpty();
    }
  }

  @Test
  void visaoAtualDeEncontroPrivadoComEntradaTardiaRetornaVisaoEntre30MinETerminaEm() {
    var ambiente = FixtureDeSalas.ambiente(relogio, LimitesSala.PADRAO);
    Encontros facade = ambiente.salas();
    Encontros.Privada criada = facade.criarPrivada(ana, Apelido.de("Ana"), Terraco.CENARIO);
    facade.consultar(ana).orElseThrow();
    relogio.avancar(Duration.ofMinutes(25));
    facade.entrarPrivado(criada.convite().valor(), bia, Apelido.de("Bia"));
    facade.consultar(bia).orElseThrow();

    relogio.avancar(Duration.ofMinutes(10));

    Visao atual = facade.visaoAtual(ana).orElseThrow();
    assertThat(atual.encontroId()).isEqualTo(criada.id());
    assertThat(atual.parceiro()).isNotNull();
    assertThat(atual.parceiro().nome()).isEqualTo("Bia");
  }

  private String abrir() {
    return encontros.criarPareada(ana, Apelido.de("Ana"), bia, Apelido.de("Bia"), Terraco.CENARIO);
  }
}
