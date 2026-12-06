package bipotheking.net.duora.admin;

import bipotheking.net.duora.conta.ConsultaDeAcessoAdministrativo;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.SessaoAtiva;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Guarda administrativa fechada: exige conta {@code ATIVA}, e-mail normalizado na allowlist
 * configurada (com veto incondicional para {@code @teste.duora.invalid}) e sessão com idade
 * estritamente menor que {@code duora.admin.sessao-maxima} (máximo absoluto {@code PT12H}).
 */
@Service
public class Administradores {

  private static final Duration MAXIMO_ABSOLUTO = Duration.ofHours(12);

  private final ConsultaDeAcessoAdministrativo consulta;
  private final Set<String> allowlist;
  private final Duration sessaoMaxima;

  @Autowired
  public Administradores(
      ConsultaDeAcessoAdministrativo consulta,
      @Value("${duora.admin.emails:}") String emailsConfigurados,
      @Value("${duora.admin.sessao-maxima:PT12H}") Duration sessaoMaxima) {
    this.consulta = Objects.requireNonNull(consulta, "consulta");
    Objects.requireNonNull(sessaoMaxima, "sessaoMaxima");
    if (sessaoMaxima.isZero()
        || sessaoMaxima.isNegative()
        || sessaoMaxima.compareTo(MAXIMO_ABSOLUTO) > 0) {
      throw new IllegalArgumentException("duora.admin.sessao-maxima deve estar entre PT1S e PT12H");
    }
    this.sessaoMaxima = sessaoMaxima;
    String bruto = emailsConfigurados == null ? "" : emailsConfigurados;
    this.allowlist =
        Arrays.stream(bruto.split(","))
            .map(String::strip)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toUnmodifiableSet());
  }

  public boolean eAdmin(ContaId conta) {
    Objects.requireNonNull(conta, "conta");
    if (allowlist.isEmpty()) {
      return false;
    }
    return consulta.emailPermitido(conta, allowlist);
  }

  public void exigir(SessaoAtiva sessao) {
    Objects.requireNonNull(sessao, "sessao");
    if (sessao.estado() != EstadoConta.ATIVA || !eAdmin(sessao.conta())) {
      throw CodigoAdmin.ACESSO_NEGADO.erro();
    }
    Instant abertura =
        consulta
            .aberturaDaSessao(sessao.id(), sessao.conta())
            .orElseThrow(CodigoAdmin.ACESSO_NEGADO::erro);
    Instant agora = consulta.agora();
    if (!agora.isBefore(abertura.plus(sessaoMaxima))) {
      throw CodigoAdmin.REAUTENTICACAO_NECESSARIA.erro();
    }
  }
}
