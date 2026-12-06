package bipotheking.net.duora.conta.infra;

import bipotheking.net.duora.conta.ConsultaDeAcessoAdministrativo;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Consulta somente leitura no dono de conta/sessão para autorização administrativa. */
@Component
class ConsultaDeAcessoAdministrativoPadrao implements ConsultaDeAcessoAdministrativo {

  private final JdbcClient jdbc;

  ConsultaDeAcessoAdministrativoPadrao(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean emailPermitido(ContaId conta, Set<String> chaves) {
    if (chaves == null || chaves.isEmpty()) {
      return false;
    }
    Optional<ContaAcesso> lida =
        jdbc.sql("select email, estado from conta where id = :id")
            .param("id", conta.valor())
            .query((rs, _) ->
                new ContaAcesso(rs.getString("email"), EstadoConta.valueOf(rs.getString("estado"))))
            .optional();
    if (lida.isEmpty() || lida.get().estado() != EstadoConta.ATIVA || lida.get().email() == null) {
      return false;
    }
    Email endereco;
    try {
      endereco = Email.de(lida.get().email());
    } catch (ErroDeNegocio _) {
      return false;
    }
    // Contas de teste (@teste.duora.invalid) nunca acessam a área administrativa,
    // independentemente da allowlist configurada.
    if (endereco.deTeste()) {
      return false;
    }
    Set<String> chavesNormalizadas = normalizarChaves(chaves);
    return chavesNormalizadas.contains(endereco.chaveDeBloqueio());
  }

  @Override
  public Optional<Instant> aberturaDaSessao(UUID sessaoId, ContaId conta) {
    return jdbc.sql(
            """
            select s.criada_em
            from sessao s
            join conta c on c.id = s.conta_id
            where s.id = :sessao
              and s.conta_id = :conta
              and c.estado = 'ATIVA'
              and s.expira_em > clock_timestamp()
            """)
        .param("sessao", sessaoId)
        .param("conta", conta.valor())
        .query((rs, _) -> rs.getObject("criada_em", OffsetDateTime.class).toInstant())
        .optional();
  }

  @Override
  public Instant agora() {
    return jdbc.sql("select clock_timestamp()")
        .query((rs, _) -> rs.getObject(1, OffsetDateTime.class).toInstant())
        .single();
  }

  private static Set<String> normalizarChaves(Set<String> brutos) {
    Set<String> resultado = new HashSet<>();
    for (String item : brutos) {
      if (item == null || item.isBlank()) {
        continue;
      }
      try {
        Email email = Email.de(item);
        if (!email.deTeste()) {
          resultado.add(email.chaveDeBloqueio());
        }
      } catch (ErroDeNegocio _) {
        // Ignora entrada malformada na allowlist sem liberar acesso.
      }
    }
    return resultado;
  }

  private record ContaAcesso(@org.jspecify.annotations.Nullable String email, EstadoConta estado) {}
}
