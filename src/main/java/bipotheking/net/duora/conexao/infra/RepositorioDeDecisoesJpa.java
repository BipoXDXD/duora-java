package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.dominio.DecisaoRegistrada;
import bipotheking.net.duora.conexao.dominio.JanelaDeDecisao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeDecisoes;
import bipotheking.net.duora.conexao.dominio.Resposta;
import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

@Repository
class RepositorioDeDecisoesJpa implements RepositorioDeDecisoes {

  private final JanelaDecisaoJpaRepository janelas;
  private final DecisaoEncontroJpaRepository decisoes;

  RepositorioDeDecisoesJpa(
      JanelaDecisaoJpaRepository janelas, DecisaoEncontroJpaRepository decisoes) {
    this.janelas = janelas;
    this.decisoes = decisoes;
  }

  @Override
  public void travarEncontro(UUID encontroId) {
    decisoes.travarEncontro(encontroId);
  }

  @Override
  public boolean abrirJanelaSeInexistente(UUID encontroId, Instant abertaEm, Instant prazo) {
    return janelas.inserirSeInexistente(encontroId, abertaEm, prazo) == 1;
  }

  @Override
  public Optional<JanelaDeDecisao> janela(UUID encontroId) {
    return janelas
        .findById(encontroId)
        .map(j -> new JanelaDeDecisao(j.encontroId(), j.abertaEm(), j.prazo(), j.concluida()));
  }

  @Override
  public void concluirJanela(UUID encontroId) {
    janelas.concluir(encontroId);
  }

  @Override
  public boolean registrar(
      UUID encontroId, ContaId conta, Resposta resposta, boolean automatica, Instant em) {
    return decisoes.inserirSeInexistente(encontroId, conta.valor(), resposta.name(), automatica, em)
        == 1;
  }

  @Override
  public void forcarNaoAutomatico(UUID encontroId, ContaId conta, Instant em) {
    decisoes.forcarNaoAutomatico(encontroId, conta.valor(), em);
  }

  @Override
  public List<DecisaoRegistrada> doEncontro(UUID encontroId) {
    return decisoes.findByIdEncontroId(encontroId).stream()
        .map(d ->
            new DecisaoRegistrada(
                d.id().encontroId(),
                new ContaId(d.id().contaId()),
                Resposta.valueOf(d.resposta()),
                d.automatica(),
                d.respondidaEm()))
        .toList();
  }

  @Override
  public List<UUID> janelasVencidas(Instant agora, int limite) {
    return janelas.vencidas(agora, PageRequest.of(0, limite));
  }

  @Override
  public int apagarDaConta(ContaId conta) {
    return decisoes.apagarPorConta(conta.valor());
  }
}
