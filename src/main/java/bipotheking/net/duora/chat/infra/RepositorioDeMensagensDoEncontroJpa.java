package bipotheking.net.duora.chat.infra;

import bipotheking.net.duora.chat.dominio.MensagemDoEncontro;
import bipotheking.net.duora.chat.dominio.RepositorioDeMensagensDoEncontro;
import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

@Repository
class RepositorioDeMensagensDoEncontroJpa implements RepositorioDeMensagensDoEncontro {

  private final MensagemEncontroJpaRepository jpa;

  RepositorioDeMensagensDoEncontroJpa(MensagemEncontroJpaRepository jpa) {
    this.jpa = jpa;
  }

  @Override
  public MensagemDoEncontro gravarTexto(
      UUID id, UUID encontroId, ContaId autor, String texto, Instant criadaEm) {
    MensagemEncontroEntity salva =
        jpa.saveAndFlush(MensagemEncontroEntity.texto(id, encontroId, autor, texto, criadaEm));
    return salva.paraDominio();
  }

  @Override
  public MensagemDoEncontro gravarImagem(
      UUID id, UUID encontroId, ContaId autor, UUID imagemId, Instant criadaEm) {
    MensagemEncontroEntity salva =
        jpa.saveAndFlush(MensagemEncontroEntity.imagem(id, encontroId, autor, imagemId, criadaEm));
    return salva.paraDominio();
  }

  @Override
  public Optional<MensagemDoEncontro> porId(UUID id) {
    return jpa.findById(id).map(MensagemEncontroEntity::paraDominio);
  }

  @Override
  public List<MensagemDoEncontro> listarDepois(UUID encontroId, long depoisSeq, int limite) {
    return jpa
        .findByEncontroIdAndSeqGreaterThanOrderBySeqAsc(
            encontroId, depoisSeq, PageRequest.of(0, limite))
        .stream()
        .map(MensagemEncontroEntity::paraDominio)
        .toList();
  }

  @Override
  public List<MensagemDoEncontro> listarUltimasDoAutor(UUID encontroId, ContaId autor, int limite) {
    return jpa
        .findByEncontroIdAndAutorOrderBySeqDesc(
            encontroId, autor.valor(), PageRequest.of(0, limite))
        .stream()
        .map(MensagemEncontroEntity::paraDominio)
        .toList();
  }

  @Override
  public void apagarPorAutor(ContaId autor) {
    jpa.apagarPorAutor(autor.valor());
  }
}
