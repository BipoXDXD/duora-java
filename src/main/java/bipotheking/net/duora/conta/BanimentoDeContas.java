package bipotheking.net.duora.conta;

/** Contrato de banimento e reversão/reativação no módulo dono de {@code conta}. */
public interface BanimentoDeContas {

  /**
   * Leva a conta para {@link EstadoConta#BANIDA}, revoga todas as sessões, bloqueia o e-mail por
   * HMAC e executa os ganchos {@link AoBanirConta} na transação. Devolve {@code false} se a conta
   * já estava banida, excluída ou em estado inelegível.
   */
  boolean banir(ContaId conta);

  /** Reativa uma conta {@link EstadoConta#SUSPENSA} devolvendo-a ao estado anterior elegível. */
  boolean reativar(ContaId conta);

  /**
   * Revoga o banimento de uma conta {@link EstadoConta#BANIDA} após provimento de recurso,
   * liberando também o bloqueio de e-mail associado a banimento.
   */
  boolean revogarBanimento(ContaId conta);
}
