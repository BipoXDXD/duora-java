package bipotheking.net.duora.conta;

import java.util.UUID;

/**
 * Sessão válida e o estado atual da conta dona dela. {@code renovada} diz se esta validação gravou
 * a renovação deslizante.
 */
public record SessaoAtiva(UUID id, ContaId conta, EstadoConta estado, boolean renovada) {}
