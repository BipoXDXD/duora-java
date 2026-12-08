package bipotheking.net.duora.game;

import static bipotheking.net.duora.game.Assento.A;
import static bipotheking.net.duora.game.Assento.B;
import static bipotheking.net.duora.game.Praia.C1;
import static bipotheking.net.duora.game.Praia.C2;
import static bipotheking.net.duora.game.Praia.CADEIRA;
import static bipotheking.net.duora.game.Praia.CENARIO;
import static bipotheking.net.duora.game.Praia.CENTRO;
import static bipotheking.net.duora.game.Praia.CESTA;
import static bipotheking.net.duora.game.Praia.FOGUEIRA;
import static bipotheking.net.duora.game.Praia.GUARDA_SOL;
import static bipotheking.net.duora.game.Praia.L1;
import static bipotheking.net.duora.game.Praia.L2;
import static bipotheking.net.duora.game.Praia.LATERAL;
import static bipotheking.net.duora.game.Praia.R1;
import static bipotheking.net.duora.game.Praia.R2;
import static bipotheking.net.duora.game.Praia.TOCHA;
import static bipotheking.net.duora.game.Praia.VIOLAO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** O Pôr do Sol Vermelho: peças, zonas, abertura, desfecho e recusas de domínio. */
class PraiaTest {

  private static final Instant AGORA = Instant.parse("2026-12-07T18:00:00Z");
  private static final Map<String, Peca> PECAS =
      Map.of(
          "CADEIRA", CADEIRA,
          "GUARDA_SOL", GUARDA_SOL,
          "VIOLAO", VIOLAO,
          "FOGUEIRA", FOGUEIRA,
          "CESTA", CESTA,
          "TOCHA", TOCHA);
  private static final Map<String, Lugar> LUGARES =
      Map.of(
          "C1", C1,
          "C2", C2,
          "L1", L1,
          "L2", L2,
          "R1", R1,
          "R2", R2);

  @Test
  void pecasNaOrdemDoContrato() {
    assertThat(CENARIO.pecas())
        .extracting(Peca::id)
        .containsExactly("cadeira", "guarda-sol", "violao", "fogueira", "cesta", "tocha");
    assertThat(CENARIO.pecas().stream().filter(Peca::obrigatoria).toList())
        .containsExactly(CADEIRA, FOGUEIRA);
    assertThat(CENARIO.da(CENTRO)).containsExactly(C1, C2);
    assertThat(CENARIO.da(LATERAL)).containsExactly(L1, L2, R1, R2);
  }

  @Test
  void lugaresNaOrdemDoContrato() {
    assertThat(CENARIO.lugares())
        .extracting(Lugar::id)
        .containsExactly("C1", "C2", "L1", "L2", "R1", "R2");
  }

  @Test
  void parametrosDoCenario() {
    assertThat(CENARIO.id()).isEqualTo("praia");
    assertThat(CENARIO.nome()).isEqualTo("O Pôr do Sol Vermelho");
    assertThat(CENARIO.limiteAntesDoParceiro()).isEqualTo(1);
    assertThat(CENARIO.duracaoSinal()).isEqualTo(Duration.ofSeconds(20));
    assertThat(CENARIO.pecasPorPessoaCompleta()).isEqualTo(2);
  }

  @Test
  void aberturaAcenderJuntoComJanelaDe5sEMaximoDe90s() {
    assertThat(CENARIO.abertura())
        .contains(
            new DefinicaoDeAbertura(
                "acender-junto", Duration.ofSeconds(5), Duration.ofSeconds(90)));
  }

  @ParameterizedTest
  @CsvSource({
    "CADEIRA, L1",
    "CADEIRA, R2",
    "FOGUEIRA, L2",
    "FOGUEIRA, R1",
    "GUARDA_SOL, C1",
    "VIOLAO, C2",
    "CESTA, C1",
    "TOCHA, C2"
  })
  void pecaForaDaSuaZonaEhRecusada(String nomePeca, String nomeLugar) {
    Peca peca = PECAS.get(nomePeca);
    Lugar lugar = LUGARES.get(nomeLugar);

    Decisao decisao = Regras.colocar(CENARIO, montando(), peca.dono(), peca, Optional.of(lugar), 0);

    assertThat(decisao).isEqualTo(new Decisao.Recusada(Recusa.LUGAR_INVALIDO));
  }

  @ParameterizedTest
  @CsvSource({"A, FOGUEIRA", "A, CESTA", "A, TOCHA", "B, CADEIRA", "B, GUARDA_SOL", "B, VIOLAO"})
  void pecaDoParceiroEhRecusada(Assento quem, String nomePeca) {
    Peca peca = PECAS.get(nomePeca);
    Lugar lugar = CENARIO.da(peca.zona()).getFirst();

    Decisao decisao = Regras.colocar(CENARIO, montando(), quem, peca, Optional.of(lugar), 0);

    assertThat(decisao).isEqualTo(new Decisao.Recusada(Recusa.PECA_ALHEIA));
  }

  @Test
  void segundaPecaAntesDoParceiroColocarAPrimeiraEhRecusada() {
    Estado estado = colocar(montando(), CADEIRA, C1);

    Decisao decisao = Regras.colocar(CENARIO, estado, A, VIOLAO, Optional.of(L1), estado.versao());

    assertThat(decisao).isEqualTo(new Decisao.Recusada(Recusa.ESPERE_PRIMEIRA_PECA));
  }

  @Test
  void confirmarSemObrigatoriasESecundariasEhRecusado() {
    Estado estado = colocar(colocar(montando(), CADEIRA, C1), FOGUEIRA, C2);

    Decisao decisao = Regras.confirmar(CENARIO, estado, A, true, estado.versao());

    assertThat(decisao).isEqualTo(new Decisao.Recusada(Recusa.INCOMPLETA));
  }

  @Test
  void lugarOcupadoPeloParceiroEhRecusado() {
    Estado estado = colocar(montando(), FOGUEIRA, C1);

    Decisao decisao = Regras.colocar(CENARIO, estado, A, CADEIRA, Optional.of(C1), estado.versao());

    assertThat(decisao).isEqualTo(new Decisao.Recusada(Recusa.LUGAR_OCUPADO));
  }

  @Test
  void resultadoMantemChavesELadoEsquerdoQuandoCadeiraEmC1() {
    Estado estado = colocar(colocar(montando(), CADEIRA, C1), FOGUEIRA, C2);
    estado = colocar(colocar(estado, GUARDA_SOL, L1), CESTA, R1);
    estado = aceito(Regras.confirmar(CENARIO, estado, A, true, estado.versao()));
    estado = aceito(Regras.confirmar(CENARIO, estado, B, true, estado.versao()));

    assertThat(Regras.resultado(CENARIO, estado).orElseThrow().valores())
        .containsExactly(
            entry("secundariaA", "guarda-sol"),
            entry("secundariaB", "cesta"),
            entry("ladoCadeira", "esquerdo"));
  }

  @Test
  void resultadoTrazLadoDireitoQuandoCadeiraEmC2() {
    Estado estado = colocar(colocar(montando(), FOGUEIRA, C1), CADEIRA, C2);
    estado = colocar(colocar(estado, VIOLAO, L2), TOCHA, R2);
    estado = aceito(Regras.confirmar(CENARIO, estado, A, true, estado.versao()));
    estado = aceito(Regras.confirmar(CENARIO, estado, B, true, estado.versao()));

    assertThat(Regras.resultado(CENARIO, estado).orElseThrow().valores())
        .containsExactly(
            entry("secundariaA", "violao"),
            entry("secundariaB", "tocha"),
            entry("ladoCadeira", "direito"));
  }

  @Test
  void ladoDaCadeiraComparaLugarPorValor() {
    Composicao composicao =
        Composicao.vazia()
            .com(CADEIRA, new Lugar("C1", new Zona("centro")))
            .com(FOGUEIRA, C2)
            .com(GUARDA_SOL, L1)
            .com(TOCHA, R1);

    assertThat(CENARIO.desfecho().de(composicao, CENARIO).valores())
        .containsEntry("ladoCadeira", "esquerdo");
  }

  @Test
  void sinalizacaoEMovimentacaoNaRevelacaoSeguemRegras() {
    Estado estado = colocar(colocar(montando(), CADEIRA, C1), FOGUEIRA, C2);
    estado = colocar(colocar(estado, VIOLAO, L1), CESTA, R1);
    Estado sinalizado = aceito(Regras.sinalizar(CENARIO, estado, A, CESTA, R2, AGORA));
    assertThat(sinalizado.sinal()).isPresent();

    Estado revelado = aceito(Regras.confirmar(CENARIO, sinalizado, A, true, sinalizado.versao()));
    revelado = aceito(Regras.confirmar(CENARIO, revelado, B, true, revelado.versao()));

    assertThat(Regras.colocar(CENARIO, revelado, A, CADEIRA, Optional.of(C2), revelado.versao()))
        .isEqualTo(new Decisao.Recusada(Recusa.FASE_INVALIDA));
  }

  private static Estado montando() {
    Estado estado = aceito(Regras.parceiroEntrou(CENARIO, Estado.inicial(), AGORA));
    estado = aceito(Regras.tocarAbertura(CENARIO, estado, A, AGORA));
    return aceito(Regras.tocarAbertura(CENARIO, estado, B, AGORA));
  }

  private static Estado colocar(Estado estado, Peca peca, Lugar lugar) {
    return aceito(
        Regras.colocar(CENARIO, estado, peca.dono(), peca, Optional.of(lugar), estado.versao()));
  }

  private static Estado aceito(Decisao decisao) {
    assertThat(decisao).isInstanceOf(Decisao.Aceita.class);
    return ((Decisao.Aceita) decisao).estado();
  }
}
