package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.pareamento.ParDeContas;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Criação, consulta e encerramento de conexões ativas entre duas contas. */
@Service
public class Conexoes {

  private final RepositorioDeConexoes repositorio;
  private final GeradorDeIds geradorDeIds;
  private final Clock relogio;

  Conexoes(RepositorioDeConexoes repositorio, GeradorDeIds geradorDeIds, Clock relogio) {
    this.repositorio = repositorio;
    this.geradorDeIds = geradorDeIds;
    this.relogio = relogio;
  }

  @Transactional
  public UUID criar(ParDeContas par, String encontroId) {
    Objects.requireNonNull(par, "par");
    Objects.requireNonNull(encontroId, "encontroId");
    return repositorio.criarOuRetornarAtiva(
        geradorDeIds.novo(), par, UUID.fromString(encontroId), relogio.instant());
  }

  public Optional<Conexao> ativaEntre(ContaId a, ContaId b) {
    Objects.requireNonNull(a, "a");
    Objects.requireNonNull(b, "b");
    if (a.equals(b)) {
      return Optional.empty();
    }
    return repositorio.ativaEntre(ParDeContas.de(a, b));
  }

  public List<Conexao> ativasDe(ContaId conta) {
    return repositorio.ativasDe(Objects.requireNonNull(conta, "conta"));
  }

  public Optional<Conexao> ativaPorId(UUID id, ContaId participante) {
    return repositorio.ativaPorId(
        Objects.requireNonNull(id, "id"), Objects.requireNonNull(participante, "participante"));
  }

  @Transactional
  public boolean desfazer(UUID id, ContaId quem) {
    return repositorio.desfazer(
        Objects.requireNonNull(id, "id"), Objects.requireNonNull(quem, "quem"), relogio.instant());
  }
}
