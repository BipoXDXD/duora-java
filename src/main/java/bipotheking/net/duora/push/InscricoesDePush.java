package bipotheking.net.duora.push;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.push.dominio.RepositorioDeInscricoes;
import bipotheking.net.duora.web.LimiteDeTaxa;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * As inscrições de Web Push das contas: até {@value #MAXIMO_POR_CONTA} navegadores por conta, um
 * endpoint numa conta só. O endpoint passa pela allowlist de {@link EnderecoDePush}; nada daqui vai
 * para log.
 */
@Service
public class InscricoesDePush {

  /** Navegadores por conta: a inscrição nova apaga a renovada há mais tempo. */
  static final int MAXIMO_POR_CONTA = 5;

  /** Regra de limite de taxa da inscrição, por conta. */
  static final String LIMITE_POR_CONTA = "push-inscricao-conta";

  /** A chave pública ECDH do navegador: um ponto P-256 sem compressão. */
  private static final int BYTES_DO_P256DH = 65;

  /** O segredo de autenticação do navegador. */
  private static final int BYTES_DO_AUTH = 16;

  private final RepositorioDeInscricoes repositorio;
  private final LimiteDeTaxa limiteDeTaxa;
  private final TransactionTemplate transacao;
  private final GeradorDeIds geradorDeIds;
  private final Clock relogio;
  private final Set<String> hostsPermitidos;

  InscricoesDePush(
      RepositorioDeInscricoes repositorio,
      LimiteDeTaxa limiteDeTaxa,
      TransactionTemplate transacao,
      GeradorDeIds geradorDeIds,
      Clock relogio,
      @Value("${duora.push.hosts-permitidos}") Set<String> hostsPermitidos) {
    this.repositorio = repositorio;
    this.limiteDeTaxa = limiteDeTaxa;
    this.transacao = transacao;
    this.geradorDeIds = geradorDeIds;
    this.relogio = relogio;
    this.hostsPermitidos = Set.copyOf(hostsPermitidos);
  }

  /**
   * Grava ou renova a inscrição do navegador para a conta. O endpoint de outra conta passa para
   * esta. Passando de {@value #MAXIMO_POR_CONTA}, a renovada há mais tempo sai.
   *
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@link CodigoPush#INSCRICAO_INVALIDA} se o
   *     endpoint não passar na allowlist ou as chaves não forem base64url do tamanho certo
   */
  public void inscrever(
      ContaId conta, @Nullable String endpoint, @Nullable String p256dh, @Nullable String auth) {
    limiteDeTaxa.consumir(LIMITE_POR_CONTA, conta.toString());
    URI uri = EnderecoDePush.validar(endpoint, hostsPermitidos);
    InscricaoDePush inscricao =
        new InscricaoDePush(
            geradorDeIds.novo(),
            conta,
            uri,
            chave(p256dh, BYTES_DO_P256DH),
            chave(auth, BYTES_DO_AUTH));
    Instant agora = relogio.instant();
    transacao.executeWithoutResult(status -> {
      repositorio.gravar(inscricao, agora);
      repositorio.manterAsMaisRecentes(conta, MAXIMO_POR_CONTA);
    });
  }

  /** Apaga a inscrição do endpoint, se for da conta; idempotente. */
  public void remover(ContaId conta, @Nullable String endpoint) {
    if (endpoint == null) {
      throw CodigoPush.INSCRICAO_INVALIDA.erro();
    }
    repositorio.remover(conta, endpoint);
  }

  /**
   * Contas com inscrição e sem aviso desde {@code desde} (um aviso dado exatamente em {@code desde}
   * conta como recente), até {@code maximo}: a primeira página de {@link #inscritasSemAvisoDesde}.
   */
  public Set<ContaId> contasInscritasSemAvisoDesde(Instant desde, int maximo) {
    return inscritasSemAvisoDesde(desde, null, maximo).stream()
        .map(InscritaSemAviso::conta)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /**
   * Uma página de contas com inscrição e sem aviso desde {@code desde}: as nunca avisadas primeiro,
   * depois as avisadas há mais tempo, no empate pela conta. A página seguinte começa depois do
   * último item desta, passado em {@code depoisDe} ({@code null} para a primeira).
   */
  public List<InscritaSemAviso> inscritasSemAvisoDesde(
      Instant desde, @Nullable InscritaSemAviso depoisDe, int maximo) {
    return repositorio.semAvisoDesde(desde, depoisDe, maximo);
  }

  public List<InscricaoDePush> daConta(ContaId conta) {
    return repositorio.daConta(conta);
  }

  public Optional<InscricaoDePush> porId(UUID id) {
    return repositorio.porId(id);
  }

  public void apagar(UUID id) {
    repositorio.apagar(id);
  }

  /** A chave como veio, se for base64url (com ou sem padding) de exatamente {@code bytes}. */
  private static String chave(@Nullable String base64Url, int bytes) {
    // O limite de texto vem antes de decodificar: base64 com padding usa 4 caracteres a cada 3
    // bytes.
    if (base64Url == null || base64Url.length() > (bytes + 2) / 3 * 4) {
      throw CodigoPush.INSCRICAO_INVALIDA.erro();
    }
    try {
      if (Base64.getUrlDecoder().decode(base64Url).length != bytes) {
        throw CodigoPush.INSCRICAO_INVALIDA.erro();
      }
    } catch (IllegalArgumentException e) {
      throw CodigoPush.INSCRICAO_INVALIDA.erro();
    }
    return base64Url;
  }
}
