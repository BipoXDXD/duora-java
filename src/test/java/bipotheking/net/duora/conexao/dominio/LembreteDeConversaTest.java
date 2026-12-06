package bipotheking.net.duora.conexao.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LembreteDeConversaTest {
  private static final Instant AGORA = Instant.parse("2026-12-05T22:00:00Z");
  private final ContaId eu = new ContaId(UUID.randomUUID());
  private final ContaId outro = new ContaId(UUID.randomUUID());
  private final LembreteDeConversa regra = new LembreteDeConversa();

  @Test
  void primeiraMensagemSoAposVinteEQuatroHoras() {
    assertThat(regra.pendencia(AGORA.minusSeconds(86399), Optional.empty(), eu, AGORA)).isEmpty();
    assertThat(regra.pendencia(AGORA.minusSeconds(86400), Optional.empty(), eu, AGORA))
        .contains(Lembrete.PRIMEIRA_MENSAGEM);
  }

  @Test
  void suaVezSoAposQuarentaEOitoHorasDaUltimaMensagemDoOutro() {
    assertThat(
            regra.pendencia(
                AGORA.minusSeconds(400000),
                Optional.of(new UltimaMensagem(outro, AGORA.minusSeconds(172799))),
                eu,
                AGORA))
        .isEmpty();
    assertThat(
            regra.pendencia(
                AGORA.minusSeconds(400000),
                Optional.of(new UltimaMensagem(outro, AGORA.minusSeconds(172800))),
                eu,
                AGORA))
        .contains(Lembrete.SUA_VEZ);
  }

  @Test
  void ultimaPropriaNuncaCobraResposta() {
    assertThat(
            regra.pendencia(
                AGORA.minusSeconds(900000),
                Optional.of(new UltimaMensagem(eu, AGORA.minusSeconds(432000))),
                eu,
                AGORA))
        .isEmpty();
  }
}
