package bipotheking.net.duora.eventos;

import bipotheking.net.duora.conta.ContaId;
import java.util.Collection;
import java.util.Set;

/**
 * Quem leva os eventos aos streams abertos. Pública só para {@code eventos.web} e os testes: os
 * outros módulos publicam pelo {@link CanalDeEventos}. A invalidação compartilhada propaga falha
 * para desfazer logout/exclusão; avisos locais e efêmeros são best effort.
 */
public interface EntregaDeEventos {

  /** Há eventos gravados novos para a conta: os streams dela leem a partir do último enviado. */
  void acordar(ContaId conta);

  /** Usa mailbox temporária por conexão existente, sem {@code id} nem replay durável. */
  void efemero(ContaId conta, Evento evento);

  /**
   * Usa mailbox temporária apenas nas conexões existentes da combinação {@code (sessaoId,
   * clienteId)}.
   */
  default void efemeroParaCliente(
      ContaId conta, java.util.UUID sessaoId, java.util.UUID clienteId, Evento evento) {
    efemero(conta, evento);
  }

  /** Se a conta tem algum lease válido em qualquer instância. */
  boolean conectada(ContaId conta);

  /** Presença global das contas pedidas, em uma consulta SQL; coleção vazia não consulta. */
  Set<ContaId> conectadas(Collection<ContaId> contas);

  /** Fecha os streams abertos da conta. */
  void encerrar(ContaId conta);

  /** Emite um evento terminal nos streams locais abertos e fecha todos os streams da conta. */
  default void encerrarComAviso(ContaId conta, Evento aviso) {
    encerrar(conta);
  }

  /** Só o efeito local, para callbacks depois de o fencing SQL já ter sido commitado. */
  void encerrarLocalmente(ContaId conta);

  /** Emite um evento terminal e fecha apenas os streams locais após o commit. */
  default void encerrarLocalmenteComAviso(ContaId conta, Evento aviso) {
    encerrarLocalmente(conta);
  }
}
