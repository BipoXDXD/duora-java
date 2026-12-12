package bipotheking.net.duora.conta.infra;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.LeituraDeContasAtivas;
import bipotheking.net.duora.nucleo.Idioma;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Consulta keyset sobre contas {@code ATIVA} que ainda não têm aviso registrado na outbox. */
@Component
class ContasAtivasJdbc implements LeituraDeContasAtivas {

  private final JdbcClient jdbc;

  ContasAtivasJdbc(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<ContaAtiva> ativasSemAvisoApos(
      @Nullable ContaId depoisDe, String tipoOutbox, String prefixoTitular, int limite) {
    if (limite <= 0) {
      throw new IllegalArgumentException("limite deve ser positivo: " + limite);
    }
    String cursor = depoisDe == null ? "" : "and conta.id > :depoisDe";
    var consulta =
        jdbc.sql(
                """
                select conta.id, conta.email, conta.idioma
                from conta
                where conta.estado = :ativa
                  and conta.email is not null
                  and not exists (
                      select 1 from outbox o
                      where o.tipo = :tipo
                        and o.titular = :prefixo || conta.id::text
                  )
                  %s
                order by conta.id
                limit :limite
                """
                    .formatted(cursor))
            .param("ativa", EstadoConta.ATIVA.name())
            .param("tipo", tipoOutbox)
            .param("prefixo", prefixoTitular)
            .param("limite", limite);
    if (depoisDe != null) {
      consulta = consulta.param("depoisDe", depoisDe.valor());
    }
    return consulta
        .query((rs, linha) ->
            new ContaAtiva(
                new ContaId(rs.getObject("id", UUID.class)),
                new Email(rs.getString("email")),
                Idioma.deCodigo(rs.getString("idioma")).orElseThrow()))
        .list();
  }
}
