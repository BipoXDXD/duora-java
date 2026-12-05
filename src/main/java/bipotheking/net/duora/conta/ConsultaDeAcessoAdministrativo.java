package bipotheking.net.duora.conta;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Consulta somente leitura no dono da conta para autorização administrativa fechada. */
public interface ConsultaDeAcessoAdministrativo {

  boolean emailPermitido(ContaId conta, Set<String> chaves);

  Optional<Instant> aberturaDaSessao(UUID sessaoId, ContaId conta);

  Instant agora();
}
