package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Persistência de recursos contra banimento e leitura de e-mail da conta sancionada. */
public interface RepositorioDeRecursos {

  record RecursoParaDecisao(
      UUID id,
      ContaId contaId,
      @Nullable Instant enviadoEm,
      @Nullable DecisaoDeRecurso decisao,
      Instant banidaEm) {}

  record LinhaDeRecursoPendente(
      UUID id,
      ContaId contaId,
      String apelido,
      String texto,
      MotivoBanimento motivoBanimento,
      @Nullable MotivoDenuncia motivoDenuncia,
      @Nullable UUID denunciaId,
      Instant banidaEm,
      Instant enviadoEm) {}

  boolean inserirSeAusente(UUID id, ContaId contaId, byte[] tokenHash, Instant expiraEm);

  Optional<String> emailDaConta(ContaId contaId);

  boolean registrarEnvio(byte[] tokenHash, String texto, Instant agora);

  List<LinhaDeRecursoPendente> pendentes(int offset, int limite);

  Optional<RecursoParaDecisao> buscarParaDecisao(UUID recursoId);

  boolean decidir(UUID recursoId, DecisaoDeRecurso decisao, ContaId admin, Instant agora);
}
