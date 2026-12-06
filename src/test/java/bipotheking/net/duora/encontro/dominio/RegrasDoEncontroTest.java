package bipotheking.net.duora.encontro.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.LimitesDoEncontro;
import bipotheking.net.duora.encontro.RetratoGravado.ParticipanteGravado;
import bipotheking.net.duora.encontro.dominio.DecisaoDoEncontro.Aceita;
import bipotheking.net.duora.encontro.dominio.DecisaoDoEncontro.Recusada;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoConvidado;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.AguardandoPresenca;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.EmAndamento;
import bipotheking.net.duora.encontro.dominio.FaseDoEncontro.Encerrado;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Composicao;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Fase;
import bipotheking.net.duora.game.Terraco;
import bipotheking.net.duora.perfil.FotoId;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class RegrasDoEncontroTest {
  private static final Instant INICIO = Instant.parse("2026-12-01T12:00:00Z");
  private static final LimitesDoEncontro PADRAO = LimitesDoEncontro.PADRAO;
  private static final Duration PRAZO_AUSENCIA = Duration.ofSeconds(60);
  private static final ContaId CONTA_A =
      new ContaId(UUID.fromString("00000000-0000-4000-8000-000000000001"));
  private static final ContaId CONTA_B =
      new ContaId(UUID.fromString("00000000-0000-4000-8000-000000000002"));
  private static final FotoId FOTO_A =
      new FotoId(UUID.fromString("00000000-0000-4000-8000-000000000003"));
  private static final ParticipanteGravado ANA =
      new ParticipanteGravado(Assento.A, CONTA_A, "Ana", Optional.of(FOTO_A));
  private static final ParticipanteGravado BIA =
      new ParticipanteGravado(Assento.B, CONTA_B, "Bia", Optional.empty());

  @Test
  void terminaEm30MinDepoisDoInicio() {
    var fase = new EmAndamento(INICIO, Optional.empty());
    assertThat(RegrasDoEncontro.terminaEm(fase, PADRAO))
        .contains(Instant.parse("2026-12-01T12:30:00Z"));
  }

  @ParameterizedTest
  @MethodSource("fasesSemInicio")
  void semInicioNaoHaTermino(FaseDoEncontro fase) {
    assertThat(RegrasDoEncontro.terminaEm(fase, PADRAO)).isEmpty();
  }

  @ParameterizedTest
  @EnumSource(MotivoEncerramento.class)
  void encerradoNaoTemNovoTerminoNemEmiteAviso(MotivoEncerramento motivo) {
    var fase = new Encerrado(motivo, INICIO.plusSeconds(600), Optional.of(Assento.A));
    assertThat(RegrasDoEncontro.terminaEm(fase, PADRAO)).isEmpty();
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(1560), PADRAO)).isFalse();
  }

  @Test
  void duracaoVemDosLimitesRecebidos() {
    var fase = new EmAndamento(INICIO, Optional.empty());
    assertThat(RegrasDoEncontro.terminaEm(fase, limitesDeDuasHoras()))
        .contains(Instant.parse("2026-12-01T14:00:00Z"));
  }

  @Test
  void pedidoDeEncerrarNaoRenovaOTempo() {
    var pedido = new PedidoDeEncerrar(Assento.B, INICIO.plusSeconds(1200));
    var fase = new EmAndamento(INICIO, Optional.of(pedido));
    assertThat(RegrasDoEncontro.terminaEm(fase, PADRAO))
        .contains(Instant.parse("2026-12-01T12:30:00Z"));
  }

  @ParameterizedTest
  @MethodSource("bordasDoAviso")
  void avisoFinalRespeitaOIntervaloDosCincoMinutos(Instant agora, boolean esperado) {
    var fase = new EmAndamento(INICIO, Optional.empty());
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, agora, PADRAO)).isEqualTo(esperado);
  }

  @Test
  void avisoUsaDuracaoEAvisoDosLimitesRecebidos() {
    var fase = new EmAndamento(INICIO, Optional.empty());
    LimitesDoEncontro limites = limitesDeDuasHoras();
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(6779), limites)).isFalse();
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(6780), limites)).isTrue();
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(7200), limites)).isFalse();
  }

  @ParameterizedTest
  @MethodSource("fasesSemInicio")
  void faseSemInicioNaoEmiteAviso(FaseDoEncontro fase) {
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(1560), PADRAO)).isFalse();
  }

  @Test
  void doisPresentesIniciamEPreservamDadosDoRetrato() {
    Estado jogo =
        new Estado(
            new Fase.Montando(),
            3,
            new Composicao(Map.of(Terraco.TELESCOPIO, Terraco.C1)),
            Set.of(Assento.A),
            Optional.empty());
    RetratoDoEncontro inicial =
        new RetratoDoEncontro(
            new AguardandoPresenca(INICIO, Set.of()),
            jogo,
            Map.of(Assento.A, ANA, Assento.B, BIA),
            Set.of(Assento.A));

    RetratoDoEncontro comA =
        aceito(RegrasDoEncontro.registrarPresenca(inicial, Assento.A, INICIO.plusSeconds(5)));
    assertThat(comA.fase()).isEqualTo(new AguardandoPresenca(INICIO, Set.of(Assento.A)));

    RetratoDoEncontro repetida =
        aceito(RegrasDoEncontro.registrarPresenca(comA, Assento.A, INICIO.plusSeconds(8)));
    assertThat(repetida.fase()).isEqualTo(new AguardandoPresenca(INICIO, Set.of(Assento.A)));

    Instant chegadaB = INICIO.plusSeconds(12);
    RetratoDoEncontro iniciado =
        aceito(RegrasDoEncontro.registrarPresenca(repetida, Assento.B, chegadaB));
    assertThat(iniciado.fase()).isEqualTo(new EmAndamento(chegadaB, Optional.empty()));
    assertThat(iniciado.jogo()).isEqualTo(jogo);
    assertThat(iniciado.participantes()).isEqualTo(inicial.participantes());
    assertThat(iniciado.consentimentoDeImagens()).containsExactly(Assento.A);

    RetratoDoEncontro semReiniciar =
        aceito(RegrasDoEncontro.registrarPresenca(iniciado, Assento.A, INICIO.plusSeconds(40)));
    assertThat(semReiniciar.fase()).isEqualTo(new EmAndamento(chegadaB, Optional.empty()));
  }

  @Test
  void presencaEmOrdemInversaTambemIniciaNoInstanteDaSegunda() {
    RetratoDoEncontro inicial =
        new RetratoDoEncontro(
            new AguardandoPresenca(INICIO, Set.of()),
            Estado.inicial(),
            Map.of(Assento.A, ANA, Assento.B, BIA),
            Set.of());

    RetratoDoEncontro comB =
        aceito(RegrasDoEncontro.registrarPresenca(inicial, Assento.B, INICIO.plusSeconds(3)));
    assertThat(comB.fase()).isEqualTo(new AguardandoPresenca(INICIO, Set.of(Assento.B)));

    Instant chegadaA = INICIO.plusSeconds(9);
    RetratoDoEncontro iniciado =
        aceito(RegrasDoEncontro.registrarPresenca(comB, Assento.A, chegadaA));
    assertThat(iniciado.fase()).isEqualTo(new EmAndamento(chegadaA, Optional.empty()));
  }

  @Test
  void aguardandoConvidadoNaoIniciaERecusaAssentoAusente() {
    RetratoDoEncontro aguardando =
        new RetratoDoEncontro(
            new AguardandoConvidado(INICIO), Estado.inicial(), Map.of(Assento.A, ANA), Set.of());

    RetratoDoEncontro mesmo =
        aceito(RegrasDoEncontro.registrarPresenca(aguardando, Assento.A, INICIO.plusSeconds(10)));
    assertThat(mesmo.fase()).isEqualTo(new AguardandoConvidado(INICIO));
    assertThat(RegrasDoEncontro.registrarPresenca(aguardando, Assento.B, INICIO.plusSeconds(10)))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
  }

  @Test
  void avisoFinalAos25Min() {
    var fase = new EmAndamento(INICIO, Optional.empty());
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(1499), PADRAO)).isFalse();
    assertThat(RegrasDoEncontro.emAvisoFinal(fase, INICIO.plusSeconds(1500), PADRAO)).isTrue();
  }

  @Test
  void pedidoEAceiteEncerramPorAcordo() {
    RetratoDoEncontro ativo = emAndamento(Optional.empty());
    Instant momentoPedido = INICIO.plusSeconds(300);
    Instant momentoAceite = INICIO.plusSeconds(310);

    RetratoDoEncontro pedido =
        aceito(RegrasDoEncontro.pedirEncerramento(ativo, Assento.A, momentoPedido, PADRAO));
    assertThat(pedido.fase())
        .isEqualTo(
            new EmAndamento(INICIO, Optional.of(new PedidoDeEncerrar(Assento.A, momentoPedido))));

    RetratoDoEncontro encerrado =
        aceito(RegrasDoEncontro.responderPedido(pedido, Assento.B, true, momentoAceite, PADRAO));
    assertThat(encerrado.fase())
        .isEqualTo(new Encerrado(MotivoEncerramento.ACORDO, momentoAceite, Optional.empty()));
  }

  @Test
  void pedidoRecusadoSome() {
    Instant momentoPedido = INICIO.plusSeconds(300);
    RetratoDoEncontro comPedido =
        emAndamento(Optional.of(new PedidoDeEncerrar(Assento.A, momentoPedido)));

    RetratoDoEncontro recusado =
        aceito(
            RegrasDoEncontro.responderPedido(
                comPedido, Assento.B, false, momentoPedido.plusSeconds(5), PADRAO));
    assertThat(recusado.fase()).isEqualTo(new EmAndamento(INICIO, Optional.empty()));
  }

  @Test
  void quemPediuNaoAceitaOProprioNemDuplicaPedidoVigente() {
    Instant momentoPedido = INICIO.plusSeconds(300);
    RetratoDoEncontro comPedido =
        emAndamento(Optional.of(new PedidoDeEncerrar(Assento.A, momentoPedido)));

    assertThat(
            RegrasDoEncontro.responderPedido(
                comPedido, Assento.A, true, momentoPedido.plusSeconds(5), PADRAO))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
    assertThat(
            RegrasDoEncontro.responderPedido(
                comPedido, Assento.A, false, momentoPedido.plusSeconds(5), PADRAO))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
    assertThat(
            RegrasDoEncontro.pedirEncerramento(
                comPedido, Assento.A, momentoPedido.plusSeconds(59), PADRAO))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
    assertThat(
            RegrasDoEncontro.pedirEncerramento(
                comPedido, Assento.B, momentoPedido.plusSeconds(59), PADRAO))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
  }

  @Test
  void pedidoVence60sERecusaAceiteDeterministico() {
    Instant momentoPedido = INICIO.plusSeconds(300);
    RetratoDoEncontro comPedido =
        emAndamento(Optional.of(new PedidoDeEncerrar(Assento.A, momentoPedido)));

    assertThat(
            RegrasDoEncontro.vencer(
                    comPedido, momentoPedido.plusSeconds(59), PADRAO, PRAZO_AUSENCIA)
                .fase())
        .isEqualTo(comPedido.fase());
    assertThat(
            RegrasDoEncontro.responderPedido(
                comPedido, Assento.B, true, momentoPedido.plusSeconds(60), PADRAO))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));

    RetratoDoEncontro expirado =
        RegrasDoEncontro.vencer(comPedido, momentoPedido.plusSeconds(60), PADRAO, PRAZO_AUSENCIA);
    assertThat(expirado.fase()).isEqualTo(new EmAndamento(INICIO, Optional.empty()));

    Instant novoMomento = momentoPedido.plusSeconds(60);
    RetratoDoEncontro substituido =
        aceito(RegrasDoEncontro.pedirEncerramento(comPedido, Assento.B, novoMomento, PADRAO));
    assertThat(substituido.fase())
        .isEqualTo(
            new EmAndamento(INICIO, Optional.of(new PedidoDeEncerrar(Assento.B, novoMomento))));
  }

  @Test
  void sairEncerraComOQuemEmQualquerFaseNaoEncerrada() {
    Instant saida = INICIO.plusSeconds(15);
    RetratoDoEncontro aguardandoConvidado =
        new RetratoDoEncontro(
            new AguardandoConvidado(INICIO), Estado.inicial(), Map.of(Assento.A, ANA), Set.of());
    RetratoDoEncontro aguardandoPresenca =
        new RetratoDoEncontro(
            new AguardandoPresenca(INICIO, Set.of(Assento.A)),
            Estado.inicial(),
            Map.of(Assento.A, ANA, Assento.B, BIA),
            Set.of());
    RetratoDoEncontro andamento = emAndamento(Optional.empty());

    assertThat(aceito(RegrasDoEncontro.sair(aguardandoConvidado, Assento.A, saida)).fase())
        .isEqualTo(new Encerrado(MotivoEncerramento.SAIU, saida, Optional.of(Assento.A)));
    assertThat(aceito(RegrasDoEncontro.sair(aguardandoPresenca, Assento.B, saida)).fase())
        .isEqualTo(new Encerrado(MotivoEncerramento.SAIU, saida, Optional.of(Assento.B)));
    assertThat(aceito(RegrasDoEncontro.sair(andamento, Assento.B, saida)).fase())
        .isEqualTo(new Encerrado(MotivoEncerramento.SAIU, saida, Optional.of(Assento.B)));
  }

  @Test
  void vencerAos30MinConvite30MinEAusencia60s() {
    RetratoDoEncontro convite =
        new RetratoDoEncontro(
            new AguardandoConvidado(INICIO), Estado.inicial(), Map.of(Assento.A, ANA), Set.of());
    assertThat(
            RegrasDoEncontro.vencer(
                    convite,
                    INICIO.plus(Duration.ofMinutes(30)).minusNanos(1),
                    PADRAO,
                    PRAZO_AUSENCIA)
                .fase())
        .isEqualTo(convite.fase());
    assertThat(
            RegrasDoEncontro.vencer(
                    convite, INICIO.plus(Duration.ofMinutes(30)), PADRAO, PRAZO_AUSENCIA)
                .fase())
        .isEqualTo(
            new Encerrado(
                MotivoEncerramento.CONVITE_EXPIROU,
                INICIO.plus(Duration.ofMinutes(30)),
                Optional.empty()));

    RetratoDoEncontro ausencia =
        new RetratoDoEncontro(
            new AguardandoPresenca(INICIO, Set.of(Assento.A)),
            Estado.inicial(),
            Map.of(Assento.A, ANA, Assento.B, BIA),
            Set.of());
    assertThat(
            RegrasDoEncontro.vencer(ausencia, INICIO.plusSeconds(60), PADRAO, PRAZO_AUSENCIA)
                .fase())
        .isEqualTo(ausencia.fase());
    assertThat(
            RegrasDoEncontro.vencer(
                    ausencia, INICIO.plusSeconds(60).plusNanos(1), PADRAO, PRAZO_AUSENCIA)
                .fase())
        .isEqualTo(
            new Encerrado(MotivoEncerramento.CANCELADO, INICIO.plusSeconds(60), Optional.empty()));

    RetratoDoEncontro ativo =
        emAndamento(
            Optional.of(new PedidoDeEncerrar(Assento.A, INICIO.plus(Duration.ofMinutes(29)))));
    assertThat(
            RegrasDoEncontro.vencer(
                    ativo,
                    INICIO.plus(Duration.ofMinutes(30)).minusNanos(1),
                    PADRAO,
                    PRAZO_AUSENCIA)
                .fase())
        .isEqualTo(ativo.fase());
    assertThat(
            RegrasDoEncontro.vencer(
                    ativo, INICIO.plus(Duration.ofMinutes(30)), PADRAO, PRAZO_AUSENCIA)
                .fase())
        .isEqualTo(
            new Encerrado(
                MotivoEncerramento.TEMPO_ESGOTADO,
                INICIO.plus(Duration.ofMinutes(30)),
                Optional.empty()));
  }

  @Test
  void encerradoNaoAceitaNada() {
    RetratoDoEncontro encerrado =
        new RetratoDoEncontro(
            new Encerrado(MotivoEncerramento.SAIU, INICIO.plusSeconds(10), Optional.of(Assento.A)),
            Estado.inicial(),
            Map.of(Assento.A, ANA, Assento.B, BIA),
            Set.of());
    Instant depois = INICIO.plusSeconds(20);

    assertThat(RegrasDoEncontro.registrarPresenca(encerrado, Assento.B, depois))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
    assertThat(RegrasDoEncontro.pedirEncerramento(encerrado, Assento.B, depois, PADRAO))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
    assertThat(RegrasDoEncontro.responderPedido(encerrado, Assento.B, true, depois, PADRAO))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
    assertThat(RegrasDoEncontro.sair(encerrado, Assento.B, depois))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
    assertThat(
            RegrasDoEncontro.encerrarPor(
                encerrado, MotivoEncerramento.BLOQUEIO, Optional.of(Assento.B), depois))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));
    assertThat(
            RegrasDoEncontro.vencer(
                encerrado, INICIO.plus(Duration.ofHours(1)), PADRAO, PRAZO_AUSENCIA))
        .isEqualTo(encerrado);
  }

  @ParameterizedTest
  @CsvSource({
    "TEMPO_ESGOTADO, TEMPO_ESGOTADO",
    "ACORDO, ACORDO",
    "CONVITE_EXPIROU, CONVITE_EXPIROU",
    "CANCELADO, CANCELADO",
    "SAIU, TERMINOU",
    "DENUNCIA, TERMINOU",
    "BLOQUEIO, TERMINOU",
    "SUSPENSAO, TERMINOU",
    "BANIMENTO, TERMINOU"
  })
  void paraQuemFicouEscondeSaidaDenunciaBloqueioESuspensao(
      MotivoEncerramento motivo, String esperado) {
    assertThat(motivo.paraQuemFicou()).isEqualTo(esperado);
  }

  @Test
  void retratoValidaInvariantesEstruturais() {
    assertThatThrownBy(() ->
            new RetratoDoEncontro(
                new AguardandoConvidado(INICIO),
                Estado.inicial(),
                Map.of(Assento.B, BIA),
                Set.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new RetratoDoEncontro(
                new AguardandoPresenca(INICIO, Set.of()),
                Estado.inicial(),
                Map.of(
                    Assento.A,
                    ANA,
                    Assento.B,
                    new ParticipanteGravado(Assento.B, CONTA_A, "Outro", Optional.empty())),
                Set.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new RetratoDoEncontro(
                new AguardandoConvidado(INICIO),
                Estado.inicial(),
                Map.of(Assento.A, ANA),
                Set.of(Assento.B)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new RetratoDoEncontro(
                new Encerrado(MotivoEncerramento.ACORDO, INICIO, Optional.empty()),
                new Estado(
                    new Fase.Montando(), 0, new Composicao(Map.of()), Set.of(), Optional.empty()),
                Map.of(Assento.A, ANA),
                Set.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void consentirImagensExigeEmAndamentoEQualquerUmDesliga() {
    RetratoDoEncontro aguardando =
        new RetratoDoEncontro(
            new AguardandoPresenca(INICIO, Set.of(Assento.A)),
            Estado.inicial(),
            Map.of(Assento.A, ANA, Assento.B, BIA),
            Set.of());
    assertThat(
            RegrasDoEncontro.consentirImagens(
                aguardando, Assento.A, true, INICIO.plusSeconds(5), PADRAO))
        .isEqualTo(new Recusada(RecusaDoEncontro.ACAO_INVALIDA));

    RetratoDoEncontro andamento = emAndamento(Optional.empty());
    RetratoDoEncontro aAceita =
        aceito(
            RegrasDoEncontro.consentirImagens(
                andamento, Assento.A, true, INICIO.plusSeconds(10), PADRAO));
    assertThat(aAceita.consentimentoDeImagens()).containsExactly(Assento.A);

    RetratoDoEncontro osDois =
        aceito(
            RegrasDoEncontro.consentirImagens(
                aAceita, Assento.B, true, INICIO.plusSeconds(12), PADRAO));
    assertThat(osDois.consentimentoDeImagens()).containsExactlyInAnyOrder(Assento.A, Assento.B);

    RetratoDoEncontro bDesliga =
        aceito(
            RegrasDoEncontro.consentirImagens(
                osDois, Assento.B, false, INICIO.plusSeconds(15), PADRAO));
    assertThat(bDesliga.consentimentoDeImagens()).containsExactly(Assento.A);
  }

  private static RetratoDoEncontro emAndamento(Optional<PedidoDeEncerrar> pedido) {
    return new RetratoDoEncontro(
        new EmAndamento(INICIO, pedido),
        Estado.inicial(),
        Map.of(Assento.A, ANA, Assento.B, BIA),
        Set.of());
  }

  private static RetratoDoEncontro aceito(DecisaoDoEncontro decisao) {
    assertThat(decisao).isInstanceOf(Aceita.class);
    return ((Aceita) decisao).retrato();
  }

  private static Stream<FaseDoEncontro> fasesSemInicio() {
    return Stream.of(
        new AguardandoConvidado(INICIO),
        new AguardandoPresenca(INICIO, Set.of()),
        new AguardandoPresenca(INICIO, Set.of(Assento.A)),
        new AguardandoPresenca(INICIO, Set.of(Assento.A, Assento.B)));
  }

  private static Stream<Arguments> bordasDoAviso() {
    return Stream.of(
        Arguments.of(INICIO.minusNanos(1), false),
        Arguments.of(INICIO, false),
        Arguments.of(INICIO.plusSeconds(1499), false),
        Arguments.of(INICIO.plusSeconds(1500).minusNanos(1), false),
        Arguments.of(INICIO.plusSeconds(1500), true),
        Arguments.of(INICIO.plusSeconds(1799), true),
        Arguments.of(INICIO.plusSeconds(1800).minusNanos(1), true),
        Arguments.of(INICIO.plusSeconds(1800), false),
        Arguments.of(INICIO.plusSeconds(1800).plusNanos(1), false));
  }

  private static LimitesDoEncontro limitesDeDuasHoras() {
    return new LimitesDoEncontro(
        Duration.ofHours(2),
        Duration.ofMinutes(7),
        Duration.ofMinutes(30),
        Duration.ofSeconds(60),
        Duration.ofSeconds(15),
        Duration.ofMinutes(5));
  }
}
