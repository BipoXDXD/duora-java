package bipotheking.net.duora.voz.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.notificacao.AutorizacaoDeAvisoDeChamada;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Revalidação sem locks da intenção {@code CHAMADA} sobre projeção própria da voz e sessão do
 * iniciador, sem depender de {@code Chamadas} ou autorizadores de outros módulos.
 */
@Component
class AutorizacaoDeAvisoDeChamadaDaVoz implements AutorizacaoDeAvisoDeChamada {

  private final JdbcClient jdbc;
  private final Sessoes sessoes;

  AutorizacaoDeAvisoDeChamadaDaVoz(JdbcClient jdbc, @Lazy Sessoes sessoes) {
    this.jdbc = Objects.requireNonNull(jdbc);
    this.sessoes = Objects.requireNonNull(sessoes);
  }

  @Override
  public boolean permite(Referencia referencia, Instant agora) {
    Objects.requireNonNull(referencia, "referencia");
    Objects.requireNonNull(agora, "agora");
    if (!agora.isBefore(referencia.limiteOriginal())) {
      return false;
    }
    Optional<ProjeccaoChamada> chamadaOpt =
        jdbc.sql(
                """
                select contexto_tipo, contexto_id, conta_a, conta_b, iniciador,
                       estado, toque_ate, encerrada_em
                from chamada_voz
                where id = :chamadaId
                """)
            .param("chamadaId", referencia.chamadaId())
            .query((rs, _) -> {
              OffsetDateTime toque = rs.getObject("toque_ate", OffsetDateTime.class);
              OffsetDateTime encerrada = rs.getObject("encerrada_em", OffsetDateTime.class);
              return new ProjeccaoChamada(
                  rs.getString("contexto_tipo"),
                  rs.getString("contexto_id"),
                  rs.getObject("conta_a", UUID.class),
                  rs.getObject("conta_b", UUID.class),
                  rs.getObject("iniciador", UUID.class),
                  rs.getString("estado"),
                  toque == null ? null : toque.toInstant(),
                  encerrada == null ? null : encerrada.toInstant());
            })
            .optional();
    if (chamadaOpt.isEmpty()) {
      return false;
    }
    ProjeccaoChamada c = chamadaOpt.get();
    UUID destino = referencia.destino();
    if (!"CONEXAO".equals(c.contextoTipo())
        || !referencia.conexaoId().toString().equals(c.contextoId())
        || !"TOCANDO".equals(c.estado())
        || c.encerradaEm() != null
        || c.toqueAte() == null
        || !c.toqueAte().equals(referencia.limiteOriginal())
        || c.iniciador().equals(destino)
        || (!c.contaA().equals(destino) && !c.contaB().equals(destino))) {
      return false;
    }

    List<ProjeccaoOcupacao> ocupacoes =
        jdbc.sql(
                """
                select conta_id, sessao_id, cliente_id, vence_em
                from ocupacao_voz
                where chamada_id = :chamadaId
                """)
            .param("chamadaId", referencia.chamadaId())
            .query((rs, _) ->
                new ProjeccaoOcupacao(
                    rs.getObject("conta_id", UUID.class),
                    rs.getObject("sessao_id", UUID.class),
                    rs.getObject("cliente_id", UUID.class),
                    rs.getObject("vence_em", OffsetDateTime.class).toInstant()))
            .list();

    ProjeccaoOcupacao ocIniciador = null;
    ProjeccaoOcupacao ocDestino = null;
    for (ProjeccaoOcupacao oc : ocupacoes) {
      if (oc.contaId().equals(c.iniciador())) {
        ocIniciador = oc;
      } else if (oc.contaId().equals(destino)) {
        ocDestino = oc;
      }
    }
    if (ocIniciador == null || ocDestino == null) {
      return false;
    }
    if (ocIniciador.sessaoId() == null
        || ocIniciador.clienteId() == null
        || !ocIniciador.venceEm().isAfter(agora)
        || !sessoes.vigente(ocIniciador.sessaoId(), new ContaId(c.iniciador()))) {
      return false;
    }
    return ocDestino.sessaoId() == null
        && ocDestino.clienteId() == null
        && ocDestino.venceEm().isAfter(agora);
  }

  private record ProjeccaoChamada(
      String contextoTipo,
      String contextoId,
      UUID contaA,
      UUID contaB,
      UUID iniciador,
      String estado,
      @Nullable Instant toqueAte,
      @Nullable Instant encerradaEm) {}

  private record ProjeccaoOcupacao(
      UUID contaId, @Nullable UUID sessaoId, @Nullable UUID clienteId, Instant venceEm) {}
}
