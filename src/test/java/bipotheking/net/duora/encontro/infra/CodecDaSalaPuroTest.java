package bipotheking.net.duora.encontro.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bipotheking.net.duora.encontro.RepositorioDeSalas.Conteudo;
import bipotheking.net.duora.encontro.RepositorioDeSalas.Pessoa;
import bipotheking.net.duora.encontro.RepositorioDeSalas.Registro;
import bipotheking.net.duora.game.Abertura;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Composicao;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.game.Fase;
import bipotheking.net.duora.game.Sinal;
import bipotheking.net.duora.game.Terraco;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class CodecDaSalaPuroTest {
  private static final Instant INICIO = Instant.parse("2026-12-01T12:00:00Z");
  private static final UUID ANA = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private static final UUID BRUNO = UUID.fromString("00000000-0000-0000-0000-000000000002");
  private static final Pessoa A = new Pessoa(Assento.A, "NomePrivado", "a".repeat(64), ANA);
  private static final Pessoa B = new Pessoa(Assento.B, "OutroNome", "b".repeat(64), BRUNO);
  private final CodecDaSala codec =
      new CodecDaSala(
          JsonMapper.builder().build(), new CatalogoDeCenarios(List.of(Terraco.CENARIO)));

  @Test
  void codecPreservaTodasAsFasesEReservas() {
    Conteudo esperando =
        new Conteudo(
            Estado.inicial(),
            Map.of(Assento.A, A),
            B,
            Set.of(Assento.A),
            Map.of(Assento.A, INICIO.plusSeconds(2)));
    assertThat(codec.ler(codec.escrever(esperando), "terraco", 1)).isEqualTo(esperando);
    codec.conferir(registro(esperando), Map.of(Assento.A, ANA, Assento.B, BRUNO));

    Composicao completa =
        new Composicao(
            Map.of(
                Terraco.TELESCOPIO,
                Terraco.C1,
                Terraco.BANCO,
                Terraco.C2,
                Terraco.MANTA,
                Terraco.L1,
                Terraco.LANTERNA,
                Terraco.R2));
    Map<Assento, Instant> toques =
        Map.of(Assento.A, INICIO.plusSeconds(3), Assento.B, INICIO.plusSeconds(4));
    for (Fase fase :
        List.of(
            new Fase.Montando(),
            new Fase.Montando(
                Optional.of(
                    new Abertura(
                        INICIO,
                        Map.of(Assento.A, INICIO.plusSeconds(1)),
                        Optional.empty(),
                        false))),
            new Fase.Montando(
                Optional.of(
                    new Abertura(INICIO, toques, Optional.of(INICIO.plusSeconds(4)), true))),
            new Fase.Montando(
                Optional.of(
                    new Abertura(INICIO, Map.of(), Optional.of(INICIO.plusSeconds(90)), false))),
            new Fase.Revelado(),
            new Fase.Revelado(Optional.of(Assento.A)))) {
      Set<Assento> prontos =
          fase instanceof Fase.Revelado ? Set.of(Assento.A, Assento.B) : Set.of(Assento.A);
      Estado estado =
          new Estado(
              fase,
              17,
              completa,
              prontos,
              Optional.of(
                  new Sinal(Terraco.LANTERNA, Assento.A, Terraco.L2, INICIO.plusSeconds(20))));
      Conteudo original =
          new Conteudo(
              estado, Map.of(Assento.A, A, Assento.B, B), B, Set.of(Assento.A, Assento.B), toques);

      Conteudo restaurado = codec.ler(codec.escrever(original), "terraco", 1);

      assertThat(restaurado).isEqualTo(original);
      codec.conferir(registro(restaurado), Map.of(Assento.A, ANA, Assento.B, BRUNO));
      assertThat(restaurado.estado().versao()).isEqualTo(17);
      assertThat(restaurado.reservado()).isEqualTo(B);
      assertThat(restaurado.reivindicados()).containsExactlyInAnyOrder(Assento.A, Assento.B);
    }
  }

  @Test
  void versaoOuIdsInvalidosNaoCarregamPayloadNaExcecao() {
    Conteudo original = new Conteudo(Estado.inicial(), Map.of(Assento.A, A), B, Set.of(), Map.of());
    String carga = codec.escrever(original);
    assertThatThrownBy(() -> codec.ler(carga, "terraco", 99))
        .isInstanceOf(IllegalStateException.class)
        .hasNoCause()
        .hasMessage("Estado persistido de sala inválido");
    assertThatThrownBy(() -> codec.ler(carga, "cenario-invalido", 1))
        .hasNoCause()
        .hasMessage("Estado persistido de sala inválido");
    assertThatThrownBy(
            () -> codec.ler(carga.replace("AGUARDANDO_PAR", "NomePrivado"), "terraco", 1))
        .hasNoCause()
        .hasMessage("Estado persistido de sala inválido");
  }

  @Test
  void projecaoDeTokenDivergenteNaoAutorizaAggregate() {
    Conteudo original =
        new Conteudo(
            Estado.inicial(),
            Map.of(Assento.A, A),
            B,
            Set.of(Assento.A),
            Map.of(Assento.A, INICIO));
    Registro correto = registro(original);
    Registro divergente =
        new Registro(
            correto.id(),
            correto.tipo(),
            correto.cenario(),
            correto.abertaEm(),
            correto.ultimaAcao(),
            correto.ocupaVagaDesde(),
            correto.resumoConvite(),
            correto.convite(),
            null,
            null,
            original,
            Map.of(Assento.A, "c".repeat(64)));

    assertThatThrownBy(() -> codec.conferir(divergente, Map.of(Assento.A, ANA, Assento.B, BRUNO)))
        .hasNoCause()
        .hasMessage("Estado persistido de sala inválido");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"abcdefghijklmnopqrstu", " NomePrivado ", "Nome\tPrivado", "Nome\u200ePrivado"})
  void apelidoPersistidoPrecisaSerValidoECanonico(String apelido) {
    Pessoa invalida = new Pessoa(Assento.A, apelido, A.resumoToken(), ANA);
    Conteudo conteudo =
        new Conteudo(Estado.inicial(), Map.of(Assento.A, invalida), B, Set.of(), Map.of());

    assertThatThrownBy(
            () -> codec.conferir(registro(conteudo), Map.of(Assento.A, ANA, Assento.B, BRUNO)))
        .isInstanceOf(IllegalStateException.class)
        .hasNoCause()
        .hasMessage("Estado persistido de sala inválido");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "anonima-sem-convite",
        "privada-b-sem-reserva",
        "b-nao-reivindicado",
        "reserva-divergente"
      })
  void conviteReservaBOcupacaoEReivindicacaoDevemSerCoerentes(String defeito) {
    Map<Assento, Instant> contatos = Map.of(Assento.A, INICIO, Assento.B, INICIO);
    Conteudo conteudo =
        new Conteudo(
            new Estado(new Fase.Montando(), 0, Composicao.vazia(), Set.of(), Optional.empty()),
            Map.of(Assento.A, A, Assento.B, B),
            B,
            Set.of(Assento.A, Assento.B),
            contatos);
    Registro registro = registro(conteudo);
    Map<Assento, UUID> contas = Map.of(Assento.A, ANA, Assento.B, BRUNO);
    switch (defeito) {
      case "anonima-sem-convite" -> {
        Pessoa anonima = new Pessoa(Assento.A, "Ana", A.resumoToken(), null);
        conteudo =
            new Conteudo(
                Estado.inicial(),
                Map.of(Assento.A, anonima),
                null,
                Set.of(),
                Map.of(Assento.A, INICIO));
        registro =
            new Registro(
                "0000000000000001",
                "ANONIMA",
                "terraco",
                INICIO,
                INICIO,
                null,
                "d".repeat(64),
                null,
                null,
                null,
                conteudo,
                Map.of(Assento.A, A.resumoToken()));
        contas = Map.of();
      }
      case "privada-b-sem-reserva" -> {
        conteudo =
            new Conteudo(
                conteudo.estado(),
                conteudo.participantes(),
                null,
                conteudo.reivindicados(),
                contatos);
        registro =
            new Registro(
                registro.id(),
                "PRIVADA",
                "terraco",
                INICIO,
                INICIO,
                null,
                registro.resumoConvite(),
                "c".repeat(22),
                null,
                null,
                conteudo,
                registro.assentosEmitidos());
      }
      case "b-nao-reivindicado" -> {
        conteudo =
            new Conteudo(
                conteudo.estado(), conteudo.participantes(), B, Set.of(Assento.A), contatos);
        registro = registro(conteudo);
      }
      case "reserva-divergente" -> {
        Pessoa divergente = new Pessoa(Assento.B, "NomeDiferente", B.resumoToken(), BRUNO);
        conteudo =
            new Conteudo(
                conteudo.estado(),
                conteudo.participantes(),
                divergente,
                conteudo.reivindicados(),
                contatos);
        registro = registro(conteudo);
      }
      default -> throw new AssertionError(defeito);
    }
    Registro corrompido = registro;
    Map<Assento, UUID> projecao = contas;

    assertThatThrownBy(() -> codec.conferir(corrompido, projecao))
        .isInstanceOf(IllegalStateException.class)
        .hasNoCause()
        .hasMessage("Estado persistido de sala inválido");
  }

  private Registro registro(Conteudo conteudo) {
    java.util.EnumMap<Assento, String> tokens = new java.util.EnumMap<>(Assento.class);
    conteudo
        .reivindicados()
        .forEach(
            assento -> tokens.put(assento, conteudo.participantes().get(assento).resumoToken()));
    return new Registro(
        "0000000000000001",
        "PAREADA",
        "terraco",
        INICIO,
        INICIO.plusSeconds(1),
        INICIO,
        "d".repeat(64),
        null,
        null,
        null,
        conteudo,
        tokens);
  }
}
