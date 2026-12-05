package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Persistência restrita da evidência de áudio de denúncia. */
public interface RepositorioDeClipesDeVoz {

  Optional<DenunciaParaClipe> localizarParaClipe(UUID denunciaId, ContaId denunciante);

  void guardar(UUID denunciaId, byte[] conteudo, int duracaoMs, Instant agora);

  Optional<byte[]> ler(UUID denunciaId);

  int expirarResolvidas(Instant agora, int limite);

  long contarExpiradas(Instant limite);

  /** Metadados mínimos da denúncia consultada para autorizar envio de clipe. */
  record DenunciaParaClipe(
      UUID id, TipoDeContextoDenuncia contextoTipo, Instant criadaEm, Instant agoraPg) {}
}
