package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.pareamento.ParPareado;
import bipotheking.net.duora.perfil.FotoId;
import bipotheking.net.duora.perfil.PerfilPublico;
import bipotheking.net.duora.perfil.Perfis;
import bipotheking.net.duora.perfil.UrlDaFoto;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import bipotheking.net.duora.sala.ConvitePrivado;
import bipotheking.net.duora.sala.EncontroAberto;
import bipotheking.net.duora.sala.OcupacaoDeEncontros;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Hospeda os encontros de {@code sala} no armazenamento compartilhado de salas. O encontro é a sala
 * ligada a contas (pareada pela fila ou privada por convite), e o id do encontro é o id da sala. O
 * convite privado nunca vai para o log.
 */
@Component
class PonteDeEncontros implements AberturaDeEncontro, OcupacaoDeEncontros {

  /** Quanto se espera que um encontro dure, para estimar quando a vaga abre. */
  static final Duration DURACAO_PREVISTA = Duration.ofMinutes(30);

  private final Encontros salas;
  private final Perfis perfis;
  private final CatalogoDeCenarios catalogo;

  PonteDeEncontros(Encontros salas, Perfis perfis, CatalogoDeCenarios catalogo) {
    this.salas = salas;
    this.perfis = perfis;
    this.catalogo = catalogo;
  }

  @Override
  public void travarEstado() {
    salas.travarEstado();
  }

  /**
   * @throws IllegalArgumentException se o cenário não existe
   * @throws IllegalStateException se uma das contas não tem perfil público (não está ativa)
   */
  @Override
  public EncontroAberto abrirPareado(ParPareado par, String cenarioId) {
    Cenario cenario = cenario(cenarioId);
    ParticipantePublico a = participante(par.a());
    ParticipantePublico b = participante(par.b());
    String id =
        salas.criarPareada(
            par.a(), a.apelido(), a.fotoEleita(), par.b(), b.apelido(), b.fotoEleita(), cenario);
    return new EncontroAberto(id, cenario.id(), par.a(), par.b());
  }

  /**
   * A criação participa da transação corrente; rollback SQL desfaz a sala e suas projeções.
   *
   * @throws IllegalArgumentException se o cenário não existe
   * @throws IllegalStateException se a conta não tem perfil público (não está ativa)
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@code JA_EM_ENCONTRO}
   */
  @Override
  public ConvitePrivado abrirPrivado(ContaId criador, String cenarioId) {
    Cenario cenario = cenario(cenarioId);
    ParticipantePublico dados = participante(criador);
    Encontros.Privada privada =
        salas.criarPrivada(criador, dados.apelido(), dados.fotoEleita(), cenario);
    return new ConvitePrivado(privada.id(), privada.convite().valor(), cenario.id());
  }

  @Override
  public void prepararPrivadosNaTransacao() {
    salas.prepararPrivadosNaTransacao();
  }

  @Override
  public ConvitePrivado abrirPrivadoNaTransacao(ContaId criador, String cenarioId) {
    Cenario cenario = cenario(cenarioId);
    ParticipantePublico dados = participante(criador);
    Encontros.Privada privada =
        salas.criarPrivadaNaTransacao(criador, dados.apelido(), dados.fotoEleita(), cenario);
    return new ConvitePrivado(privada.id(), privada.convite().valor(), cenario.id());
  }

  /**
   * A entrada participa da transação corrente; rollback SQL restaura o convite e a reserva.
   *
   * @throws bipotheking.net.duora.nucleo.ErroDeNegocio {@code CONVITE_INVALIDO} se o convite não
   *     está mais aberto; {@code JA_EM_ENCONTRO} se o convidado já está num encontro
   * @throws IllegalStateException se o convidado não tem perfil público (não está ativo)
   */
  @Override
  public EncontroAberto entrarPrivado(String convite, ContaId convidado) {
    ParticipantePublico dados = participante(convidado);
    Encontros.EntradaPrivada entrada =
        salas.entrarPrivado(convite, convidado, dados.apelido(), dados.fotoEleita());
    return new EncontroAberto(entrada.id(), entrada.cenario().id(), entrada.criador(), convidado);
  }

  @Override
  public EncontroAberto entrarPrivadoPorId(String encontroId, ContaId criador, ContaId convidado) {
    ParticipantePublico dados = participante(convidado);
    Encontros.EntradaPrivada entrada =
        salas.entrarPrivadoPorId(
            encontroId, criador, convidado, dados.apelido(), dados.fotoEleita());
    return new EncontroAberto(entrada.id(), entrada.cenario().id(), entrada.criador(), convidado);
  }

  @Override
  public Optional<ConvitePorId> convitePorId(String encontroId, ContaId criador) {
    return salas.convitePorId(encontroId, criador);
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

  @Override
  public Optional<AcompanhamentoDoEncontro> acompanhar(
      String encontroId, Collection<ContaId> contas) {
    return salas.acompanhar(encontroId, contas);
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
    return salas.inicioDasVagas();
  }

  private Cenario cenario(String cenarioId) {
    return catalogo
        .porId(cenarioId)
        .orElseThrow(() -> new IllegalArgumentException("Cenário desconhecido: " + cenarioId));
  }

  private record ParticipantePublico(Apelido apelido, Optional<FotoId> fotoEleita) {}

  private ParticipantePublico participante(ContaId conta) {
    PerfilPublico perfil =
        perfis
            .publico(conta)
            .orElseThrow(() -> new IllegalStateException("Conta sem perfil público: " + conta));
    Optional<FotoId> fotoEleita = perfil.fotoBorradaUrl().flatMap(UrlDaFoto::idDeBorrada);
    return new ParticipantePublico(Apelido.de(perfil.apelido()), fotoEleita);
  }
}
