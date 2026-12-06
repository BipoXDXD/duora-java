package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Extensão transacional de {@link Denuncias} para preparar e aplicar cortes do contexto denunciado
 * dentro da mesma transação, após os efeitos proprietários da denúncia.
 */
public interface EfeitoDaDenunciaRegistrada {

  Set<TipoDeContextoDenuncia> tipos();

  void preparar();

  void aplicar(
      UUID denunciaId, ContaId denunciante, ContextoResolvido contexto, Optional<UUID> conexaoId);
}
