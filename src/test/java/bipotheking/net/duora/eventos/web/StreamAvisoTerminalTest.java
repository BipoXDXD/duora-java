package bipotheking.net.duora.eventos.web;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.eventos.Evento;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Entrega atômica de aviso terminal de conta ({@code moderacao.conta}) mesmo quando a sessão já foi
 * revogada/invalidada, seguida do fechamento completo do stream.
 */
class StreamAvisoTerminalTest extends FixtureDeStreams {

  @Test
  void encerrarComAvisoEntregaPayloadMesmoComEnvelopeInvalidoEFechaStream() throws Exception {
    Captura captura = abrir(streamsA);

    // Simula sessão já revogada e geração incrementada no banco antes do encerramento local.
    jdbc.sql("delete from sessao where conta_id = :conta")
        .param("conta", sessao.conta().valor())
        .update();
    a.streams.encerrar(sessao.conta());

    streamsA.encerrarComAviso(
        sessao.conta(),
        new Evento(
            "moderacao.conta", Map.of("situacao", "BANIDA", "motivo", "Violação dos termos.")));

    String bloco = captura.proximo();
    assertThat(bloco).contains("moderacao.conta");
    assertThat(bloco).contains("BANIDA");
    assertThat(bloco).contains("Violação dos termos.");

    captura.esperarFim();

    // Eventos posteriores não são mais aceitos no stream fechado.
    streamsA.acordar(sessao.conta());
    streamsA.efemeroParaCliente(
        sessao.conta(),
        sessao.id(),
        UUID.randomUUID(),
        new Evento("moderacao.conta", Map.of("x", 1)));
    assertThat(captura.blocos).isEmpty();
  }

  @Test
  void banimentoRemotoEntregaModeracaoContaAntesDeFecharViaVerificar() throws Exception {
    Captura captura = abrir(streamsB);
    publicar(a, "fila.antesDoBanimento");
    assertThat(captura.proximo()).contains("fila.antesDoBanimento");

    a.transacao.executeWithoutResult(_ -> {
      a.eventos.travarConta(sessao.conta());
      a.eventos.gravar(
          sessao.conta(),
          new Evento("moderacao.conta", Map.of("situacao", "BANIDA", "motivo", "Violação remota.")),
          Instant.now());
      a.jdbc
          .sql("update conta set estado = 'BANIDA' where id = :conta")
          .param("conta", sessao.conta().valor())
          .update();
      a.jdbc
          .sql("delete from sessao where conta_id = :conta")
          .param("conta", sessao.conta().valor())
          .update();
      a.streams.encerrar(sessao.conta());
    });

    String bloco = captura.proximo();
    assertThat(bloco).contains("moderacao.conta");
    assertThat(bloco).contains("BANIDA");
    assertThat(bloco).contains("Violação remota.");

    captura.esperarFim();
    assertThat(streamsB.conectada(sessao.conta())).isFalse();
  }

  @Test
  void logoutRemotoNaoReenviaModeracaoContaAnteriorAoStream() throws Exception {
    a.transacao.executeWithoutResult(_ -> {
      a.eventos.travarConta(sessao.conta());
      a.eventos.gravar(
          sessao.conta(),
          new Evento(
              "moderacao.conta", Map.of("situacao", "SUSPENSA", "motivo", "Suspensão antiga.")),
          Instant.now());
    });

    Captura captura = abrir(streamsB);
    publicar(a, "fila.ativo");
    assertThat(captura.proximo()).contains("fila.ativo");

    sessoes.sair(sessao.conta(), token);

    captura.esperarFim();
    assertThat(captura.blocos).noneMatch(bloco -> bloco.contains("moderacao.conta"));
  }
}
