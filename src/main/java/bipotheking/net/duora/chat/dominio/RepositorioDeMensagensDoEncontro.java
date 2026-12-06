package bipotheking.net.duora.chat.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistência das mensagens do chat do encontro. */
public interface RepositorioDeMensagensDoEncontro {

  MensagemDoEncontro gravarTexto(
      UUID id, UUID encontroId, ContaId autor, String texto, Instant criadaEm);

  MensagemDoEncontro gravarImagem(
      UUID id, UUID encontroId, ContaId autor, UUID imagemId, Instant criadaEm);

  Optional<MensagemDoEncontro> porId(UUID id);

  List<MensagemDoEncontro> listarDepois(UUID encontroId, long depoisSeq, int limite);

  List<MensagemDoEncontro> listarUltimasDoAutor(UUID encontroId, ContaId autor, int limite);

  void apagarPorAutor(ContaId autor);
}
