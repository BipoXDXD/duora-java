package bipotheking.net.duora.conta.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.Idioma;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Porta das contas no banco. */
public interface RepositorioDeContas {

  /**
   * Cria a conta {@code PENDENTE} com o e-mail e o idioma em que ela recebe e-mails. Vazio quando o
   * e-mail já tem conta, inclusive a criada por uma transação concorrente: o insert espera o commit
   * dela e não grava nada.
   */
  Optional<ContaId> criarPendente(Email email, Idioma idioma);

  /** Como {@link #criarPendente(Email, Idioma)}, em português. */
  default Optional<ContaId> criarPendente(Email email) {
    return criarPendente(email, Idioma.PT);
  }

  Optional<Conta> porEmail(Email email);

  boolean existePorEmail(Email email);

  Optional<Conta> porId(ContaId id);

  /** As contas pedidas que existem, numa consulta só, em qualquer ordem. */
  List<Conta> porIds(Collection<ContaId> ids);

  /**
   * Trava a linha da conta ({@code for update}) até o fim da transação do chamador e a relê já com
   * a trava: o estado lido não muda até o commit. Vazio se a conta não existe.
   */
  Optional<Conta> travar(ContaId id);

  /**
   * Grava a data de nascimento e leva a conta a {@code AGUARDANDO_VERIFICACAO} num UPDATE
   * condicional: só sai de {@code PENDENTE}, e só um entre concorrentes vence.
   *
   * @return se a conta estava {@code PENDENTE} e mudou
   */
  boolean marcarAguardandoVerificacao(ContaId id, LocalDate nascimento);

  /**
   * Leva a conta a {@code EXCLUIDA}, apagando o e-mail e a data de nascimento, num UPDATE
   * condicional: só sai dos estados disponíveis ({@code PENDENTE}, {@code AGUARDANDO_VERIFICACAO},
   * {@code ATIVA}). Excluir a suspensa ou a banida liberaria o e-mail para um cadastro novo;
   * repetir a exclusão mudaria o instante de onde conta o prazo de retenção. Só mexe na linha da
   * conta: aceites, sessões, links e outbox ficam a cargo do chamador.
   *
   * @return se a conta estava num estado disponível e foi excluída
   */
  boolean excluir(ContaId id, Instant agora);

  /**
   * Leva a conta a {@code ATIVA}, com {@code ativadaEm} = {@code agora}, num UPDATE condicional: só
   * sai de {@code AGUARDANDO_VERIFICACAO}, e só um entre concorrentes vence.
   *
   * @return se a conta estava {@code AGUARDANDO_VERIFICACAO} e mudou
   */
  boolean ativar(ContaId id, Instant agora);

  /**
   * Leva a conta a {@code SUSPENSA} num UPDATE condicional: só sai de {@code
   * AGUARDANDO_VERIFICACAO} ou {@code ATIVA}, preservando a obrigatoriedade da data de nascimento
   * no banco.
   *
   * @return se a conta mudou para {@code SUSPENSA}
   */
  boolean suspender(ContaId id);

  /**
   * Leva a conta a {@code BANIDA} num UPDATE condicional: só sai de {@code AGUARDANDO_VERIFICACAO},
   * {@code ATIVA} ou {@code SUSPENSA}, preservando a obrigatoriedade da data de nascimento no
   * banco.
   *
   * @return se a conta mudou para {@code BANIDA}
   */
  boolean banir(ContaId id);

  /**
   * Reativa uma conta {@code SUSPENSA}, devolvendo-a a {@code ATIVA} se já tiver {@code ativadaEm}
   * ou a {@code AGUARDANDO_VERIFICACAO} caso contrário.
   *
   * @return se a conta estava {@code SUSPENSA} e foi reativada
   */
  boolean reativar(ContaId id);

  /**
   * Revoga o banimento de uma conta {@code BANIDA}, devolvendo-a a {@code ATIVA} se já tiver {@code
   * ativadaEm} ou a {@code AGUARDANDO_VERIFICACAO} caso contrário.
   *
   * @return se a conta estava {@code BANIDA} e teve o banimento revogado
   */
  boolean revogarBanimento(ContaId id);
}
