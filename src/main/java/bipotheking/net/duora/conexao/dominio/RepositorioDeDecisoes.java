package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistência das janelas de prazo e respostas privadas de decisão. */
public interface RepositorioDeDecisoes {

  void travarEncontro(UUID encontroId);

  boolean abrirJanelaSeInexistente(UUID encontroId, Instant abertaEm, Instant prazo);

  Optional<JanelaDeDecisao> janela(UUID encontroId);

  void concluirJanela(UUID encontroId);

  boolean registrar(
      UUID encontroId, ContaId conta, Resposta resposta, boolean automatica, Instant em);

  void forcarNaoAutomatico(UUID encontroId, ContaId conta, Instant em);

  List<DecisaoRegistrada> doEncontro(UUID encontroId);

  List<UUID> janelasVencidas(Instant agora, int limite);

  int apagarDaConta(ContaId conta);
}
