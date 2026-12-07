package bipotheking.net.duora.piloto.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.IntervaloDeDia;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Persistência dos feedbacks pós-encontro ({@code V141}). */
public interface RepositorioDeFeedback {

  boolean existe(UUID encontroId, ContaId conta);

  boolean inserir(
      UUID encontroId,
      ContaId conta,
      RespostaDeFeedback resposta,
      Optional<Comentario> comentario,
      Instant criadoEm);

  Map<RespostaDeFeedback, Long> contarPorDia(IntervaloDeDia dia, Set<ContaId> excluir);

  int zerarComentariosLote(Instant limite, int tamanhoLote);

  long contarComentariosVencidos(Instant limite);

  void apagarDaConta(ContaId conta);
}
