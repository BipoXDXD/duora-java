package bipotheking.net.duora.sala.dominio;

import java.time.Instant;
import java.util.List;

/** As esperas concluídas (tabela {@code espera_concluida}, V55), sem a conta. */
public interface RepositorioDeEsperas {

  /** Grava a espera, na transação atual quando há uma. */
  void registrar(Espera espera);

  /** As esperas que terminaram em {@code limite} ou depois. */
  List<Espera> desde(Instant limite);
}
