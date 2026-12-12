package bipotheking.net.duora.conta;

import bipotheking.net.duora.conta.dominio.Conta;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.MetodoDeVerificacao;
import bipotheking.net.duora.conta.dominio.RepositorioDeAceites;
import bipotheking.net.duora.conta.dominio.RepositorioDeContas;
import bipotheking.net.duora.conta.dominio.RepositorioDeVerificacoes;
import bipotheking.net.duora.conta.dominio.ResultadoDoCadastro;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.nucleo.Origem;
import bipotheking.net.duora.web.CodigoWeb;
import bipotheking.net.duora.web.LimiteDeTaxa;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Entrada direta e isolada para smoke e agentes com e-mails {@code @teste.duora.invalid}. Exige
 * {@code duora.teste.habilitado=true} e segredo de pelo menos 32 caracteres. Nunca registra o
 * segredo nem o e-mail em log.
 */
@Service
@ConditionalOnProperty(name = "duora.teste.habilitado", havingValue = "true")
public class EntradaDeTeste {

  static final int TAMANHO_MINIMO_SEGREDO = 32;
  static final String LIMITE_POR_IP = "teste-sessao";
  static final LocalDate NASCIMENTO_PADRAO = LocalDate.of(1995, 1, 1);
  private static final String PREFIXO_BEARER = "Bearer ";
  private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

  private static final Logger LOG = LoggerFactory.getLogger(EntradaDeTeste.class);

  private final byte[] segredoUtf8;
  private final LimiteDeTaxa limiteDeTaxa;
  private final RepositorioDeContas contas;
  private final RepositorioDeAceites aceites;
  private final RepositorioDeVerificacoes verificacoes;
  private final DocumentosLegais documentos;
  private final Sessoes sessoes;
  private final ContaIndisponivel contaIndisponivel;
  private final TransactionTemplate transacao;
  private final Clock relogio;

  EntradaDeTeste(
      @Value("${duora.teste.segredo:}") @Nullable String segredo,
      LimiteDeTaxa limiteDeTaxa,
      RepositorioDeContas contas,
      RepositorioDeAceites aceites,
      RepositorioDeVerificacoes verificacoes,
      DocumentosLegais documentos,
      Sessoes sessoes,
      ContaIndisponivel contaIndisponivel,
      TransactionTemplate transacao,
      Clock relogio) {
    if (segredo == null || segredo.isBlank() || segredo.length() < TAMANHO_MINIMO_SEGREDO) {
      throw new IllegalStateException(
          "duora.teste.segredo precisa ter pelo menos 32 caracteres quando"
              + " duora.teste.habilitado=true");
    }
    this.segredoUtf8 = segredo.getBytes(StandardCharsets.UTF_8);
    this.limiteDeTaxa = limiteDeTaxa;
    this.contas = contas;
    this.aceites = aceites;
    this.verificacoes = verificacoes;
    this.documentos = documentos;
    this.sessoes = sessoes;
    this.contaIndisponivel = contaIndisponivel;
    this.transacao = transacao;
    this.relogio = relogio;
  }

  /** Resultado da entrada de teste; o {@code toString} oculta o token de sessão. */
  public record ResultadoDaEntradaDeTeste(
      String tokenDaSessao, ContaId contaId, boolean cadastroConcluido, boolean verificada) {

    @Override
    public String toString() {
      return "ResultadoDaEntradaDeTeste[tokenDaSessao=***, contaId="
          + contaId
          + ", cadastroConcluido="
          + cadastroConcluido
          + ", verificada="
          + verificada
          + "]";
    }
  }

  /**
   * Valida o Bearer token, exige e-mail {@code @teste.duora.invalid}, garante a conta ativa com
   * cadastro concluído e verificação aprovada e abre sessão.
   */
  public ResultadoDaEntradaDeTeste entrar(
      @Nullable String cabecalhoAutorizacao,
      @Nullable String emailBruto,
      @Nullable LocalDate nascimento,
      Origem origem,
      Idioma idioma) {
    limiteDeTaxa.consumirPorIp(LIMITE_POR_IP, origem.ip());
    if (!autorizado(cabecalhoAutorizacao)) {
      throw new ErroDeNegocio(CodigoWeb.NAO_AUTENTICADO, "Entre para continuar.");
    }
    Email email = Email.de(emailBruto);
    if (!ContasDeTesteDoAmbiente.eDeTeste(email.valor()) || !email.deTeste()) {
      throw new ErroDeNegocio(CodigoEmail.EMAIL_INVALIDO, "Confira o e-mail digitado.");
    }
    LocalDate dataDeNascimento = nascimento != null ? nascimento : NASCIMENTO_PADRAO;
    ResultadoDaEntradaDeTeste resultado =
        transacao.execute(
            _ -> garantirContaAtivaEAbrirSessao(email, dataDeNascimento, origem, idioma));
    if (resultado == null) {
      throw new IllegalStateException("A transação da entrada de teste não devolveu resultado");
    }
    return resultado;
  }

  private boolean autorizado(@Nullable String cabecalho) {
    if (cabecalho == null || !cabecalho.startsWith(PREFIXO_BEARER)) {
      return false;
    }
    String token = cabecalho.substring(PREFIXO_BEARER.length());
    return MessageDigest.isEqual(segredoUtf8, token.getBytes(StandardCharsets.UTF_8));
  }

  private ResultadoDaEntradaDeTeste garantirContaAtivaEAbrirSessao(
      Email email, LocalDate dataDeNascimento, Origem origem, Idioma idioma) {
    Instant agora = relogio.instant();
    ContaId id = obterOuCriarContaId(email, idioma);
    Conta conta =
        contas
            .travar(id)
            .orElseThrow(() -> new IllegalStateException("Conta de teste inexistente: " + id));
    if (!conta.estado().disponivel()) {
      throw contaIndisponivel.erro(conta.id(), conta.estado());
    }
    if (conta.estado() == EstadoConta.PENDENTE) {
      ResultadoDoCadastro cadastro =
          conta.concluirCadastro(dataDeNascimento, LocalDate.ofInstant(agora, FUSO));
      if (cadastro instanceof ResultadoDoCadastro.RecusadoPorIdade) {
        throw CodigoCadastro.MENOR_DE_IDADE.erro();
      }
      if (!contas.marcarAguardandoVerificacao(conta.id(), dataDeNascimento)) {
        throw CodigoCadastro.CADASTRO_JA_CONCLUIDO.erro();
      }
    }
    aceites.gravar(
        conta.id(), DocumentoLegal.TERMOS, documentos.atual(DocumentoLegal.TERMOS, idioma), agora);
    aceites.gravar(
        conta.id(),
        DocumentoLegal.PRIVACIDADE,
        documentos.atual(DocumentoLegal.PRIVACIDADE, idioma),
        agora);
    if (conta.estado() != EstadoConta.ATIVA) {
      contas.ativar(conta.id(), agora);
    }
    verificacoes.gravarAprovacao(conta.id(), MetodoDeVerificacao.ESTIMATIVA_FACIAL, agora);
    String tokenDaSessao = sessoes.abrir(conta.id(), origem);
    LOG.info("Sessão de teste aberta para a conta {}", conta.id());
    return new ResultadoDaEntradaDeTeste(tokenDaSessao, conta.id(), true, true);
  }

  private ContaId obterOuCriarContaId(Email email, Idioma idioma) {
    Optional<Conta> existente = contas.porEmail(email);
    if (existente.isPresent()) {
      return existente.get().id();
    }
    Optional<ContaId> criada = contas.criarPendente(email, idioma);
    if (criada.isPresent()) {
      return criada.get();
    }
    return contas
        .porEmail(email)
        .map(Conta::id)
        .orElseThrow(
            () -> new IllegalStateException("A conta de teste criada em paralelo sumiu do banco"));
  }
}
