package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.moderacao.NovaDenuncia;
import java.time.Instant;
import java.util.UUID;

/** Persistência de denúncias com idempotência por denunciante e contexto. */
public interface RepositorioDeDenuncias {

  UUID registrarSeInexistente(UUID novoId, NovaDenuncia denuncia, Instant criadaEm);
}
