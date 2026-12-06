package bipotheking.net.duora.voz.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.voz.ClienteDeVoz;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.ParticipantesDaVoz;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistência compartilhada de chamadas e ocupações exclusivas de voz. */
public interface RepositorioDeChamadas {

  Chamada abrir(
      ContextoDeVoz contexto,
      ParticipantesDaVoz participantes,
      ContaId iniciador,
      ClienteDeVoz cliente);

  Chamada atualizar(
      UUID chamadaId, ContaId conta, ClienteDeVoz cliente, long negociacao, AcaoDaChamada acao);

  Chamada retomar(UUID chamadaId, ContaId conta, ClienteDeVoz cliente, boolean substituir);

  Optional<Chamada> atualDe(ContaId conta);

  Optional<Chamada> porId(UUID chamadaId);

  Optional<Chamada> ativaNoContexto(ContextoDeVoz contexto);

  Chamada exigirDonoParaSinal(UUID chamadaId, ContaId conta, ClienteDeVoz cliente, long negociacao);

  List<Chamada> encerrarLoteJaAutorizado(
      Collection<ContextoDeVoz> contextos, Collection<ContaId> contas);

  int encerrarContexto(ContextoDeVoz contexto);

  int expirar(int limite);

  Instant agora();
}
