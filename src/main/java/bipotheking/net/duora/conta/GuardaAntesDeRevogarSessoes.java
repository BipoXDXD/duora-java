package bipotheking.net.duora.conta;

/**
 * Guarda da conta adquirida antes de remover sessões, preservando a ordem global de travas ({@code
 * A -> S -> voz -> streams}) sem criar dependência de {@code conta} para {@code sala}.
 */
public interface GuardaAntesDeRevogarSessoes {

  void travar(ContaId conta);
}
