package bipotheking.net.duora.admin;

import bipotheking.net.duora.conta.ConsultaDeAcessoAdministrativo;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.moderacao.DestinatariosDeAlertaDeModeracao;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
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
public class Administradores implements DestinatariosDeAlertaDeModeracao {

  private static final Duration MAXIMO_ABSOLUTO = Duration.ofHours(12);
  private static final int MAXIMO_EMAIL_TOTAL = 254;
  private static final int MAXIMO_PARTE_LOCAL = 64;
  private static final Pattern ROTULO_DOMINIO = Pattern.compile("[a-z0-9-]+");
  private static final Pattern ESPACO_OU_CONTROLE = Pattern.compile("[\\s\\p{Z}\\p{Cc}\\p{Cf}]");
  private static final String DOMINIO_DE_TESTE = "@teste.duora.invalid";

  private final ConsultaDeAcessoAdministrativo consulta;
  private final Set<String> allowlist;
  private final List<String> destinatariosDeAlerta;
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
    this.destinatariosDeAlerta =
        Arrays.stream(bruto.split(","))
            .map(Administradores::normalizarDestinatarioValido)
            .flatMap(Optional::stream)
            .distinct()
            .sorted()
            .toList();
  }

  @Override
  public List<String> emails() {
    return destinatariosDeAlerta;
  }

  private static Optional<String> normalizarDestinatarioValido(String bruto) {
    if (bruto == null) {
      return Optional.empty();
    }
    String normalizado = bruto.strip().toLowerCase(Locale.ROOT);
    if (normalizado.isEmpty()
        || normalizado.length() > MAXIMO_EMAIL_TOTAL
        || normalizado.endsWith(DOMINIO_DE_TESTE)
        || ESPACO_OU_CONTROLE.matcher(normalizado).find()) {
      return Optional.empty();
    }
    int arroba = normalizado.indexOf('@');
    if (arroba < 1 || arroba > MAXIMO_PARTE_LOCAL || arroba != normalizado.lastIndexOf('@')) {
      return Optional.empty();
    }
    String[] rotulos = normalizado.substring(arroba + 1).split("\\.", -1);
    if (rotulos.length < 2) {
      return Optional.empty();
    }
    for (String rotulo : rotulos) {
      if (!ROTULO_DOMINIO.matcher(rotulo).matches()) {
        return Optional.empty();
      }
    }
    return Optional.of(normalizado);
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
