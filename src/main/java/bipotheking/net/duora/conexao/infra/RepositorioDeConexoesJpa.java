package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.conexao.Conexao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.pareamento.ParDeContas;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
class RepositorioDeConexoesJpa implements RepositorioDeConexoes {

  private final ConexaoJpaRepository jpa;

  RepositorioDeConexoesJpa(ConexaoJpaRepository jpa) {
    this.jpa = jpa;
  }

  @Override
  public UUID criarOuRetornarAtiva(
      UUID novoId, ParDeContas par, @Nullable UUID encontroId, Instant criadaEm) {
    int inseridas =
        jpa.inserirSeNaoAtiva(
            novoId, par.menor().valor(), par.maior().valor(), encontroId, criadaEm);
    if (inseridas == 1) {
      return novoId;
    }
    return jpa.ativaEntre(par.menor().valor(), par.maior().valor())
        .map(ConexaoEntity::id)
        .orElseThrow(
            () -> new IllegalStateException("Conexão ativa esperada após conflito no par"));
  }

  @Override
  public Optional<Conexao> ativaEntre(ParDeContas par) {
    return jpa.ativaEntre(par.menor().valor(), par.maior().valor()).map(this::visao);
  }

  @Override
  public List<Conexao> ativasDe(ContaId conta) {
    return jpa.ativasDe(conta.valor()).stream().map(this::visao).toList();
  }

  @Override
  public Optional<Conexao> ativaPorId(UUID id, ContaId participante) {
    return jpa.ativaPorId(id, participante.valor()).map(this::visao);
  }

  @Override
  public Optional<Conexao> porIdParticipada(UUID id, ContaId participante) {
    return jpa.porIdParticipada(id, participante.valor()).map(this::visao);
  }

  @Override
  public Optional<Conexao> ativaPorIdParaAtualizar(UUID id, ContaId participante) {
    return jpa.ativaPorIdParaAtualizar(id, participante.valor()).map(this::visao);
  }

  @Override
  public Optional<Conexao> ativaEntreParaAtualizar(ParDeContas par) {
    return jpa.ativaEntreParaAtualizar(par.menor().valor(), par.maior().valor()).map(this::visao);
  }

  @Override
  public List<Conexao> ativasDaContaParaAtualizar(ContaId conta) {
    return jpa.ativasDaContaParaAtualizar(conta.valor()).stream().map(this::visao).toList();
  }

  @Override
  public boolean desfazer(UUID id, ContaId quem, Instant agora) {
    return jpa.desfazer(id, quem.valor(), agora) == 1;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void travarTodasDaConta(ContaId conta) {
    jpa.travarTodasDaConta(conta.valor());
  }

  @Override
  public int desfazerTodasDaConta(ContaId conta, Instant agora) {
    int esperadas = ativasDaContaParaAtualizar(conta).size();
    int alteradas = jpa.desfazerTodasDaConta(conta.valor(), agora);
    if (alteradas != esperadas) {
      throw new IllegalStateException(
          "Quantidade de conexões revogadas divergiu das linhas travadas");
    }
    return alteradas;
  }

  private Conexao visao(ConexaoEntity entity) {
    return new Conexao(
        entity.id(),
        new ParDeContas(new ContaId(entity.contaMenor()), new ContaId(entity.contaMaior())),
        entity.criadaEm());
  }
}
