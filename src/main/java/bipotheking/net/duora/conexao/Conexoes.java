package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeConexoes;
import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.Bloqueios;
import bipotheking.net.duora.nucleo.GeradorDeIds;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.sala.GuardasDeContas;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Criação, consulta e encerramento de conexões ativas entre duas contas. */
@Service
public class Conexoes {

  private final RepositorioDeConexoes repositorio;
  private final GeradorDeIds geradorDeIds;
  private final Clock relogio;
  private final GuardasDeContas guardas;
  private final ConsultaDeContas contas;
  private final Bloqueios bloqueios;
  private final VetosDePar vetos;
  private final ApplicationEventPublisher eventos;

  Conexoes(
      RepositorioDeConexoes repositorio,
      GeradorDeIds geradorDeIds,
      Clock relogio,
      GuardasDeContas guardas,
      ConsultaDeContas contas,
      Bloqueios bloqueios,
      VetosDePar vetos,
      ApplicationEventPublisher eventos) {
    this.repositorio = repositorio;
    this.geradorDeIds = geradorDeIds;
    this.relogio = relogio;
    this.guardas = guardas;
    this.contas = contas;
    this.bloqueios = bloqueios;
    this.vetos = vetos;
    this.eventos = eventos;
  }

  @Transactional
  public UUID criar(ParDeContas par, String encontroId) {
    Objects.requireNonNull(par, "par");
    Objects.requireNonNull(encontroId, "encontroId");
    // O chamador já obteve A/R antes de E; nunca adquirir essas guardas tardiamente aqui.
    exigirParDisponivel(par);
    if (vetos.motivo(par).isPresent() && repositorio.ativaEntre(par).isEmpty()) {
      throw CodigoConexao.CONEXAO_INEXISTENTE.erro();
    }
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

  /** Consulta autorizada de leitura sem locks, reutilizando o predicado ativo e sem bloqueio. */
  public Optional<Conexao> ativaPorIdAutorizada(UUID id, ContaId participante) {
    return ativaPorId(id, participante).filter(conexao -> parAtivoSemBloqueio(conexao.par()));
  }

  @Transactional
  public boolean desfazer(UUID id, ContaId quem) {
    Conexao preliminar =
        repositorio
            .porIdParticipada(
                Objects.requireNonNull(id, "id"), Objects.requireNonNull(quem, "quem"))
            .orElseThrow(CodigoConexao.CONEXAO_INEXISTENTE::erro);
    guardas.travar(List.of(preliminar.par().menor(), preliminar.par().maior()));
    return desfazerNaTransacao(id, quem);
  }

  /** Exige A dos dois participantes, já adquiridas pelo escritor antes de C. */
  @Transactional(propagation = Propagation.MANDATORY)
  public Conexao exigirAtivaParaAtualizar(UUID id, ContaId participante) {
    Conexao conexao =
        repositorio
            .ativaPorIdParaAtualizar(id, participante)
            .orElseThrow(CodigoConexao.CONEXAO_INEXISTENTE::erro);
    exigirParAtivoSemBloqueio(conexao.par());
    return conexao;
  }

  /** Revoga com as guardas herdadas, sem adquirir A ou R depois de C. */
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean desfazerNaTransacao(UUID id, ContaId quem) {
    Conexao conexao = repositorio.ativaPorIdParaAtualizar(id, quem).orElse(null);
    if (conexao == null) {
      repositorio.porIdParticipada(id, quem).orElseThrow(CodigoConexao.CONEXAO_INEXISTENTE::erro);
      return false;
    }
    Instant agora = relogio.instant();
    if (!repositorio.desfazer(id, quem, agora)) {
      throw new IllegalStateException("Conexão travada não foi revogada");
    }
    eventos.publishEvent(new ConexaoDesfeita(id, conexao.par(), agora));
    return true;
  }

  private void exigirParDisponivel(ParDeContas par) {
    exigirParAtivoSemBloqueio(par);
    if (vetos.motivo(par).filter(motivo -> motivo != MotivoVeto.CONECTADOS).isPresent()) {
      throw CodigoConexao.CONEXAO_INEXISTENTE.erro();
    }
  }

  private void exigirParAtivoSemBloqueio(ParDeContas par) {
    if (!parAtivoSemBloqueio(par)) {
      throw CodigoConexao.CONEXAO_INEXISTENTE.erro();
    }
  }

  private boolean parAtivoSemBloqueio(ParDeContas par) {
    var atuais = contas.porIds(List.of(par.menor(), par.maior()));
    return atuais.size() == 2
        && atuais.values().stream().allMatch(conta -> conta.ativa())
        && !bloqueios.bloqueado(par.menor(), par.maior());
  }
}
