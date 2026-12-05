package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.moderacao.NovaDenuncia;
import java.time.Instant;
import java.util.UUID;

/** Persistência de denúncias com idempotência por denunciante e contexto. */
public interface RepositorioDeDenuncias {

  UUID registrarSeInexistente(UUID novoId, NovaDenuncia denuncia, Instant criadaEm);

  /** Fecha somente a pendente na versão esperada, sem renovar prazo em retries. */
  boolean resolver(UUID id, SituacaoDenuncia situacao, long versaoEsperada, Instant em);
}
