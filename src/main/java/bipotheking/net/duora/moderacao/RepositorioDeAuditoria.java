package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.dominio.Nota;
import bipotheking.net.duora.moderacao.dominio.TipoDeAcao;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistência somente-inclusão de {@code acao_admin}. */
public interface RepositorioDeAuditoria {

  record LinhaDeAuditoria(
      long seq,
      ContaId admin,
      TipoDeAcao tipo,
      Optional<ContaId> alvo,
      Optional<String> referencia,
      Optional<String> nota,
      Instant criadaEm) {}

  void inserir(
      UUID id,
      ContaId admin,
      TipoDeAcao tipo,
      Optional<ContaId> alvo,
      Optional<String> referencia,
      Optional<Nota> nota,
      Instant criadaEm);

  List<LinhaDeAuditoria> listarAntesDe(Optional<Long> antesDeSeq, int limite);
}
