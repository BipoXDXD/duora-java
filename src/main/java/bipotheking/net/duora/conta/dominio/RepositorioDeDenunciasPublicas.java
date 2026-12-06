package bipotheking.net.duora.conta.dominio;

import bipotheking.net.duora.conta.DenunciaPublicaPendente;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Porta das denúncias públicas no banco. A leitura e a resolução ficam com a moderação. */
public interface RepositorioDeDenunciasPublicas {

  /** Grava a denúncia como pendente, na transação do chamador. */
  void gravar(UUID id, DenunciaPublica denuncia, Instant criadaEm);

  List<DenunciaPublicaPendente> pendentes(int offset, int limite);

  boolean resolver(UUID id, Instant resolvidaEm);

  boolean existe(UUID id);

  long contarPendentes();

  Optional<Instant> maisAntigaPendente();
}
