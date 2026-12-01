package bipotheking.net.duora.room;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.pareamento.ParPareado;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.ConvitePrivado;
import bipotheking.net.duora.sala.EncontroAberto;
import bipotheking.net.duora.sala.OcupacaoDeEncontros;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Hospeda os encontros de {@code sala} nas salas em memória até a Etapa 5. O encontro é a sala
 * ligada a contas (pareada pela fila ou privada por convite), e o id do encontro é o id da sala. O
 * convite privado nunca vai para o log.
 */
@Component
class PonteDeEncontros implements AberturaDeEncontro, OcupacaoDeEncontros {

  /** Quanto se espera que um encontro dure, para estimar quando a vaga abre. */
  static final Duration DURACAO_PREVISTA = Duration.ofMinutes(30);

  private final Salas salas;
  private final Perfis perfis;
  private final CatalogoDeCenarios catalogo;

  PonteDeEncontros(Salas salas, Perfis perfis, CatalogoDeCenarios catalogo) {
    this.salas = salas;
    this.perfis = perfis;
    this.catalogo = catalogo;
  }

  /**
   * @throws IllegalArgumentException se o cenário não existe
   * @throws IllegalStateException se uma das contas não tem perfil público (não está ativa)
   */
  @Override
  public EncontroAberto abrirPareado(ParPareado par, String cenarioId) {
    Cenario cenario = cenario(cenarioId);
    String id = salas.criarPareada(par.a(), apelido(par.a()), par.b(), apelido(par.b()), cenario);
    return new EncontroAberto(id, cenario.id(), par.a(), par.b());
  }

  /**
   * Dentro de uma transação, a sala acompanha o desfecho dela: se a transação voltar atrás, a sala
   * é cancelada e não fica órfã.
   *
   * @throws IllegalArgumentException se o cenário não existe
   * @throws IllegalStateException se a conta não tem perfil público (não está ativa)
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@code JA_EM_ENCONTRO}
   */
  @Override
  public ConvitePrivado abrirPrivado(ContaId criador, String cenarioId) {
    Cenario cenario = cenario(cenarioId);
    Salas.Privada privada = salas.criarPrivada(criador, apelido(criador), cenario);
    seVoltarAtras(() -> salas.cancelar(privada.id()));
    return new ConvitePrivado(privada.id(), privada.convite().valor(), cenario.id());
  }

  /**
   * Dentro de uma transação, a entrada acompanha o desfecho dela: se a transação voltar atrás, o
   * convite volta a valer.
   *
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@code CONVITE_INVALIDO} se o convite não
   *     está mais aberto; {@code JA_EM_ENCONTRO} se o convidado já está num encontro
   * @throws IllegalStateException se o convidado não tem perfil público (não está ativo)
   */
  @Override
  public EncontroAberto entrarPrivado(String convite, ContaId convidado) {
    Salas.EntradaPrivada entrada = salas.entrarPrivado(convite, convidado, apelido(convidado));
    seVoltarAtras(() -> salas.devolverConvite(entrada.id(), convidado));
    return new EncontroAberto(entrada.id(), entrada.cenario().id(), entrada.criador(), convidado);
  }

  @Override
  public Optional<ContaId> criadorDoConvite(String convite) {
    return salas.criadorDoConvite(convite);
  }

  @Override
  public Optional<String> encontroAtivoDe(ContaId conta) {
    return salas.salaAtivaDe(conta);
  }

  @Override
  public boolean ativo(String encontroId) {
    return salas.encontroAtivo(encontroId);
  }

  @Override
  public void cancelarDaContaExcluida(ContaId conta) {
    salas.cancelarDaContaExcluida(conta);
  }

  @Override
  public void cancelar(String encontroId) {
    salas.cancelar(encontroId);
  }

  @Override
  public boolean presente(String encontroId, ContaId conta) {
    return salas.presente(encontroId, conta);
  }

  /** Pareadas ativas e privadas com convidado; o convite aberto não ocupa vaga. */
  @Override
  public int ativos() {
    return inicioDasVagas().size();
  }

  @Override
  public List<Instant> terminosPrevistos() {
    return inicioDasVagas().stream().map(inicio -> inicio.plus(DURACAO_PREVISTA)).sorted().toList();
  }

  private List<Instant> inicioDasVagas() {
    return salas.encontrosAtivos().stream()
        .flatMap(sala -> sala.ocupaVagaDesde().stream())
        .toList();
  }

  /** Desfaz o efeito em memória se a transação em curso não chegar ao commit. */
  private static void seVoltarAtras(Runnable desfazer) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            if (status != STATUS_COMMITTED) {
              desfazer.run();
            }
          }
        });
  }

  private Cenario cenario(String cenarioId) {
    return catalogo
        .porId(cenarioId)
        .orElseThrow(() -> new IllegalArgumentException("Cenário desconhecido: " + cenarioId));
  }

  private Apelido apelido(ContaId conta) {
    String apelido =
        perfis
            .publico(conta)
            .orElseThrow(() -> new IllegalStateException("Conta sem perfil público: " + conta))
            .apelido();
    return Apelido.de(apelido);
  }
}
