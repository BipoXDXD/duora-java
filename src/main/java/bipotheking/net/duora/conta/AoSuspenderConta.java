package bipotheking.net.duora.conta;

/**
 * Gancho executado na mesma transação da suspensão antes de gravar {@link EstadoConta#SUSPENSA}
 * para manter a ordem global de travas (salas antes de {@code conta}).
 */
public interface AoSuspenderConta {

  void aoSuspender(ContaId conta);
}
