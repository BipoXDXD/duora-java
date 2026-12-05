package bipotheking.net.duora.voz;

import bipotheking.net.duora.conta.ContaId;
import java.util.Optional;

/** Porta de autorização dos contextos de voz implementada pelos módulos donos. */
public interface AutorizacaoDeVoz {

  TipoDeContexto tipo();

  /** Leitura sem locks nem aquisição de guardas para identificar participantes ativos. */
  Optional<ParticipantesDaVoz> participantesAtivos(ContextoDeVoz contexto, ContaId conta);

  /** Revalida o contexto na transação da escrita usando as guardas próprias do dono. */
  ParticipantesDaVoz exigirAtivoParaAtualizar(ContextoDeVoz contexto, ContaId conta);
}
