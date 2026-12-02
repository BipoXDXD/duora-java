package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import java.util.Optional;

/**
 * Resolve o outro participante e, quando aplicável, o encontro a partir de um contexto participado
 * por {@code quem}.
 */
public interface ResolvedorDeContexto {

  TipoDeContextoDenuncia tipo();

  Optional<ContextoResolvido> resolver(ContaId quem, String referencia);
}
