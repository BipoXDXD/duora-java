package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.ContextoDeStream;
import bipotheking.net.duora.eventos.FiltroDeEventoEfemero;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.voz.AutorizacaoDeVoz;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.ParticipantesDaVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Revalida {@code voz.sinal} antes do envio SSE via consulta curta somente leitura e sem locks SQL;
 * qualquer divergência ou falha nega a entrega.
 */
@Component
public class FiltroDeSinalDeVoz implements FiltroDeEventoEfemero {

  private final JdbcClient jdbc;
  private final JsonMapper json;
  private final Sessoes sessoes;
  private final ObjectProvider<AutorizacaoDeVoz> autorizadores;
  private final TransactionTemplate leitura;

  FiltroDeSinalDeVoz(
      JdbcClient jdbc,
      JsonMapper json,
      @Lazy Sessoes sessoes,
      ObjectProvider<AutorizacaoDeVoz> autorizadores,
      PlatformTransactionManager gerenciadorDeTransacoes) {
    this.jdbc = Objects.requireNonNull(jdbc);
    this.json = Objects.requireNonNull(json);
    this.sessoes = Objects.requireNonNull(sessoes);
    this.autorizadores = Objects.requireNonNull(autorizadores);
    TransactionTemplate tx =
        new TransactionTemplate(Objects.requireNonNull(gerenciadorDeTransacoes));
    tx.setReadOnly(true);
    this.leitura = tx;
  }

  @Override
  public boolean permite(ContextoDeStream stream, String nome, String dadosJson) {
    if (!"voz.sinal".equals(nome)) {
      return true;
    }
    if (stream.clienteId().isEmpty()) {
      return false;
    }
    UUID clienteId = stream.clienteId().get();
    PayloadMinimo payload = lerPayload(dadosJson);
    if (payload == null) {
      return false;
    }
    try {
      return Boolean.TRUE.equals(leitura.execute(_ -> verificar(stream, clienteId, payload)));
    } catch (RuntimeException falha) {
      return false;
    }
  }

  private boolean verificar(ContextoDeStream stream, UUID clienteId, PayloadMinimo payload) {
    if (!sessoes.vigente(stream.sessao(), stream.conta())) {
      return false;
    }
    Optional<ProjeccaoSinal> encontrada =
        jdbc.sql(
                """
                select c.contexto_tipo, c.contexto_id, c.conta_a, c.conta_b, c.negociacao,
                       (o.sessao_id = :sessao and o.cliente_id = :cliente
                        and o.vence_em > clock_timestamp()) as dono_valido
                from chamada_voz c
                join ocupacao_voz o on o.chamada_id = c.id and o.conta_id = :conta
                where c.id = :chamadaId
                  and c.encerrada_em is null
                  and c.estado = 'ATIVA'
                """)
            .param("sessao", stream.sessao())
            .param("cliente", clienteId)
            .param("conta", stream.conta().valor())
            .param("chamadaId", payload.chamadaId())
            .query((rs, _) ->
                new ProjeccaoSinal(
                    rs.getString("contexto_tipo"),
                    rs.getString("contexto_id"),
                    new ContaId(rs.getObject("conta_a", UUID.class)),
                    new ContaId(rs.getObject("conta_b", UUID.class)),
                    rs.getLong("negociacao"),
                    rs.getBoolean("dono_valido")))
            .optional();
    if (encontrada.isEmpty()) {
      return false;
    }
    ProjeccaoSinal p = encontrada.get();
    if (!p.donoValido() || p.negociacao() != payload.negociacao()) {
      return false;
    }
    ParDeContas par = ParDeContas.de(p.contaA(), p.contaB());
    if (!par.contem(stream.conta())) {
      return false;
    }
    TipoDeContexto tipo = TipoDeContexto.valueOf(p.contextoTipo());
    ContextoDeVoz contexto = new ContextoDeVoz(tipo, p.contextoId());
    return autorizadores.stream()
        .filter(a -> a.tipo() == tipo)
        .findFirst()
        .flatMap(a -> a.participantesAtivos(contexto, stream.conta()))
        .map(ParticipantesDaVoz::par)
        .filter(par::equals)
        .isPresent();
  }

  private PayloadMinimo lerPayload(String dadosJson) {
    try {
      JsonNode tree = json.readTree(dadosJson);
      JsonNode chamadaNode = tree.get("chamadaId");
      JsonNode negociacaoNode = tree.get("negociacao");
      if (chamadaNode == null
          || !chamadaNode.isString()
          || negociacaoNode == null
          || !negociacaoNode.isIntegralNumber()) {
        return null;
      }
      long neg = negociacaoNode.asLong();
      if (neg < 0) {
        return null;
      }
      return new PayloadMinimo(UUID.fromString(chamadaNode.asString()), neg);
    } catch (RuntimeException falha) {
      return null;
    }
  }

  private record PayloadMinimo(UUID chamadaId, long negociacao) {}

  private record ProjeccaoSinal(
      String contextoTipo,
      String contextoId,
      ContaId contaA,
      ContaId contaB,
      long negociacao,
      boolean donoValido) {}
}
