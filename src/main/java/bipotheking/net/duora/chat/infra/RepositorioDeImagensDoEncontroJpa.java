package bipotheking.net.duora.chat.infra;

import bipotheking.net.duora.chat.dominio.ImagemDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeImagensDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Repository;

@Repository
class RepositorioDeImagensDoEncontroJpa implements RepositorioDeImagensDoEncontro {

  private final ImagemEncontroJpaRepository imagens;
  private final ImagemOcultaJpaRepository ocultas;

  RepositorioDeImagensDoEncontroJpa(
      ImagemEncontroJpaRepository imagens, ImagemOcultaJpaRepository ocultas) {
    this.imagens = imagens;
    this.ocultas = ocultas;
  }

  @Override
  public ImagemDoEncontro gravar(ImagemDoEncontro imagem) {
    return imagens.saveAndFlush(ImagemEncontroEntity.de(imagem)).paraDominio();
  }

  @Override
  public Optional<ImagemDoEncontro> porId(UUID id) {
    return imagens.findById(id).map(ImagemEncontroEntity::paraDominio);
  }

  @Override
  public Map<UUID, ImagemDoEncontro> porIds(Collection<UUID> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    return imagens.findByIdIn(ids).stream()
        .map(ImagemEncontroEntity::paraDominio)
        .collect(Collectors.toMap(ImagemDoEncontro::id, Function.identity()));
  }

  @Override
  public boolean estaOcultaPara(UUID imagemId, ContaId conta) {
    return ocultas.existsByIdImagemIdAndIdContaId(imagemId, conta.valor());
  }

  @Override
  public Set<UUID> ocultasPara(Collection<UUID> imagemIds, ContaId conta) {
    if (imagemIds.isEmpty()) {
      return Set.of();
    }
    return ocultas.findByIdContaIdAndIdImagemIdIn(conta.valor(), imagemIds).stream()
        .map(entidade -> entidade.id().imagemId())
        .collect(Collectors.toUnmodifiableSet());
  }

  @Override
  public void ocultarPara(UUID imagemId, ContaId conta) {
    ocultas.ocultar(imagemId, conta.valor());
  }

  @Override
  public void apagarPorId(UUID id) {
    imagens.apagarPorId(id);
  }

  @Override
  public List<UUID> apagarPorAutor(ContaId autor) {
    List<UUID> ids = imagens.idsPorAutor(autor.valor());
    if (!ids.isEmpty()) {
      imagens.apagarPorAutor(autor.valor());
    }
    return ids;
  }

  @Override
  public void apagarOcultasPorConta(ContaId conta) {
    ocultas.apagarPorConta(conta.valor());
  }
}
