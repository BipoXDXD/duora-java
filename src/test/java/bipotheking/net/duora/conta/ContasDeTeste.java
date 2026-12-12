package bipotheking.net.duora.conta;

import bipotheking.net.duora.nucleo.GeradorDeIds;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Cria contas direto no banco, já com uma sessão aberta, para os testes de quem precisa de alguém
 * logado (C4, F e as Etapas 3 e 4). O e-mail é {@code <id>@teste.duora.invalid}; a conta excluída
 * fica sem e-mail, como manda o esquema. Com marcador, o e-mail é {@code
 * <id>+<marcador>@teste.duora.invalid}, que os falsos da verificação de idade leem. Só {@link
 * #criarReal} sai com {@code <id>@real.duora.invalid}, que não é marcado como conta de teste.
 */
@Component
public class ContasDeTeste {

  private static final LocalDate NASCIMENTO_PADRAO = LocalDate.of(1990, 5, 10);
  private static final String DOMINIO = "@teste.duora.invalid";
  private static final String DOMINIO_REAL = "@real.duora.invalid";

  /** Estados de quem já passou pela ativação: eles têm {@code ativada_em}. */
  private static final Set<EstadoConta> JA_ATIVADAS =
      EnumSet.of(EstadoConta.ATIVA, EstadoConta.SUSPENSA, EstadoConta.BANIDA);

  private final JdbcClient jdbc;
  private final Clock relogio;
  private final GeradorDeIds geradorDeIds;
  private final Sessoes sessoes;

  ContasDeTeste(JdbcClient jdbc, Clock relogio, GeradorDeIds geradorDeIds, Sessoes sessoes) {
    this.jdbc = jdbc;
    this.relogio = relogio;
    this.geradorDeIds = geradorDeIds;
    this.sessoes = sessoes;
  }

  /** A conta e o cookie da sessão aberta para ela. */
  public record ContaDeTeste(ContaId id, String cookie) {}

  /**
   * Conta no estado pedido, criada agora, com sessão aberta. Ativa, suspensa e banida saem com
   * {@code ativada_em} = agora; excluída sai sem e-mail e com {@code excluida_em} = agora.
   */
  public ContaDeTeste criar(EstadoConta estado, @Nullable LocalDate nascimento) {
    return inserir(estado, nascimento, DOMINIO);
  }

  /**
   * Conta aguardando verificação com o marcador na parte local do e-mail ({@code
   * <id>+<marcador>@teste.duora.invalid}): os falsos da prova de vida e do documento respondem por
   * ele. Vários marcadores se juntam com {@code +}, como em {@code idade19+docmenor}.
   */
  public ContaDeTeste criarAguardando(String marcador, LocalDate nascimento) {
    return inserir(EstadoConta.AGUARDANDO_VERIFICACAO, nascimento, "+" + marcador + DOMINIO);
  }

  private ContaDeTeste inserir(
      EstadoConta estado, @Nullable LocalDate nascimento, String depoisDoId) {
    UUID id = geradorDeIds.novo();
    OffsetDateTime agora = OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC);
    boolean excluida = estado == EstadoConta.EXCLUIDA;
    jdbc.sql(
            """
            insert into conta
                (id, email, estado, data_nascimento, criada_em, ativada_em, excluida_em, de_teste)
            values
                (:id, :email, :estado, :nascimento, :agora, :ativadaEm, :excluidaEm, :deTeste)
            """)
        .param("id", id)
        .param("email", excluida ? null : id + depoisDoId)
        .param("deTeste", ContasDeTesteDoAmbiente.eDeTeste(depoisDoId))
        .param("estado", estado.name())
        .param("nascimento", nascimento)
        .param("agora", agora)
        .param("ativadaEm", JA_ATIVADAS.contains(estado) ? agora : null)
        .param("excluidaEm", excluida ? agora : null)
        .update();
    ContaId conta = new ContaId(id);
    return new ContaDeTeste(conta, "duora_sessao=" + sessoes.abrir(conta, OrigemDeTeste.LOCAL));
  }

  /** Conta ativa, nascida em 1990-05-10, ativada agora. */
  public ContaDeTeste criarAtiva() {
    return criar(EstadoConta.ATIVA, NASCIMENTO_PADRAO);
  }

  /**
   * Conta ativa, com a idade verificada por estimativa facial e perfil só de amizade, com o apelido
   * dado e bio vazia: pronta para a fila. O perfil entra direto no banco, na versão 1.
   */
  public ContaDeTeste criar(String apelido, LocalDate nascimento) {
    return comPerfil(criar(EstadoConta.ATIVA, nascimento), apelido);
  }

  /**
   * Como {@link #criar(String, LocalDate)}, mas com o e-mail {@code <id>@real.duora.invalid}: a
   * conta não sai marcada como de teste, para os testes de "real × teste".
   */
  public ContaDeTeste criarReal(String apelido, LocalDate nascimento) {
    return comPerfil(inserir(EstadoConta.ATIVA, nascimento, DOMINIO_REAL), apelido);
  }

  /**
   * Conta ativa com e-mail explícito (fora de {@code @teste.duora.invalid}), pronta para testes de
   * acesso administrativo ou autenticação real em testes.
   */
  public ContaDeTeste criarComEmail(
      EstadoConta estado, String email, @Nullable LocalDate nascimento) {
    UUID id = geradorDeIds.novo();
    OffsetDateTime agora = OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC);
    boolean excluida = estado == EstadoConta.EXCLUIDA;
    jdbc.sql(
            """
            insert into conta
                (id, email, estado, data_nascimento, criada_em, ativada_em, excluida_em, de_teste)
            values
                (:id, :email, :estado, :nascimento, :agora, :ativadaEm, :excluidaEm, :deTeste)
            """)
        .param("id", id)
        .param("email", excluida ? null : email.strip().toLowerCase())
        .param("deTeste", ContasDeTesteDoAmbiente.eDeTeste(email))
        .param("estado", estado.name())
        .param("nascimento", nascimento)
        .param("agora", agora)
        .param("ativadaEm", JA_ATIVADAS.contains(estado) ? agora : null)
        .param("excluidaEm", excluida ? agora : null)
        .update();
    ContaId conta = new ContaId(id);
    return new ContaDeTeste(conta, "duora_sessao=" + sessoes.abrir(conta, OrigemDeTeste.LOCAL));
  }

  /** Conta ativa verificada com perfil pronto e e-mail explícito para papel administrativo. */
  public ContaDeTeste criarAdmin(String email, String apelido) {
    return comPerfil(criarComEmail(EstadoConta.ATIVA, email, NASCIMENTO_PADRAO), apelido);
  }

  private ContaDeTeste comPerfil(ContaDeTeste conta, String apelido) {
    verificar(conta.id());
    OffsetDateTime agora = OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC);
    jdbc.sql(
            """
            insert into perfil (conta_id, apelido, quer_amizade, quer_namoro, bio, versao,
                criado_em, atualizado_em)
            values (:conta, :apelido, true, false, '', 1, :agora, :agora)
            """)
        .param("conta", conta.id().valor())
        .param("apelido", apelido)
        .param("agora", agora)
        .update();
    return conta;
  }

  /**
   * Conta ativa, nascida em 1990-05-10, com a idade verificada por estimativa facial e sem perfil.
   */
  public ContaDeTeste criarVerificada() {
    ContaDeTeste conta = criarAtiva();
    verificar(conta.id());
    return conta;
  }

  private void verificar(ContaId conta) {
    jdbc.sql(
            """
            insert into verificacao_idade (conta_id, metodo, aprovada_em)
            values (:conta, 'ESTIMATIVA_FACIAL', :agora)
            """)
        .param("conta", conta.valor())
        .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
  }

  /** Troca o idioma dos e-mails e avisos da conta para inglês. */
  public void usarIngles(ContaId conta) {
    jdbc.sql("update conta set idioma = 'en' where id = :id").param("id", conta.valor()).update();
  }
}
