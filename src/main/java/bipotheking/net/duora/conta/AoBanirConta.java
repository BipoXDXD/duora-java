package bipotheking.net.duora.conta;

/**
 * Gancho executado na mesma transação do banimento antes de gravar {@link EstadoConta#BANIDA},
 * mantendo a ordem global de travas (voz/salas antes de {@code conta}).
 */
public interface AoBanirConta {

  void aoBanir(ContaId conta);
}
