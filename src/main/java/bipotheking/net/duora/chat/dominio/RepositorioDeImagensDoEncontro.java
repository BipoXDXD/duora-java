package bipotheking.net.duora.chat.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Persistência das imagens enviadas no chat do encontro e ocultações por conta. */
public interface RepositorioDeImagensDoEncontro {

  ImagemDoEncontro gravar(ImagemDoEncontro imagem);

  Optional<ImagemDoEncontro> porId(UUID id);

  Map<UUID, ImagemDoEncontro> porIds(Collection<UUID> ids);

  boolean estaOcultaPara(UUID imagemId, ContaId conta);

  Set<UUID> ocultasPara(Collection<UUID> imagemIds, ContaId conta);

  void ocultarPara(UUID imagemId, ContaId conta);

  void apagarPorId(UUID id);

  List<UUID> apagarPorAutor(ContaId autor);

  void apagarOcultasPorConta(ContaId conta);
}
