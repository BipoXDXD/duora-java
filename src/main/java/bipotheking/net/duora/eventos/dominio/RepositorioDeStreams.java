package bipotheking.net.duora.eventos.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.eventos.Evento;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Autoridade compartilhada das conexões; nenhuma decisão depende do mapa local de emissores. */
public interface RepositorioDeStreams {
  record Registro(
      UUID id, UUID instancia, ContaId conta, UUID sessao, long geracao, Optional<UUID> clienteId) {
    public Registro(UUID id, UUID instancia, ContaId conta, UUID sessao, long geracao) {
      this(id, instancia, conta, sessao, geracao, Optional.empty());
    }
  }

  enum Situacao {
    ATIVO,
    SUBSTITUIDO,
    INVALIDO
  }

  record Efemero(UUID stream, String nome, String dadosJson) {
    @Override
    public String toString() {
      return "Efemero[dados omitidos]";
    }
  }

  default Registro abrir(
      UUID id, UUID instancia, ContaId conta, UUID sessao, Duration lease, Duration maxima) {
    return abrir(id, instancia, conta, sessao, Optional.empty(), lease, maxima);
  }

  Registro abrir(
      UUID id,
      UUID instancia,
      ContaId conta,
      UUID sessao,
      Optional<UUID> clienteId,
      Duration lease,
      Duration maxima);

  Situacao situacao(Registro registro);

  Map<UUID, Situacao> renovar(UUID instancia, Collection<UUID> streams, Duration lease);

  Set<ContaId> conectadas(Collection<ContaId> contas);

  void encerrar(ContaId conta);

  void excluir(ContaId conta);

  void fechar(UUID instancia, Collection<UUID> streams);

  void fecharInstancia(UUID instancia);

  void publicarEfemero(ContaId conta, Evento evento, Duration validade);

  default void publicarEfemeroParaCliente(
      ContaId conta, UUID sessaoId, UUID clienteId, Evento evento, Duration validade) {
    publicarEfemero(conta, evento, validade);
  }

  List<Efemero> retirarEfemeros(UUID instancia, int limite);

  int expirar(int limite);
}
