package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.game.Assento;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Contrato persistido V80. Mutações participam da transação do chamador. */
public interface RepositorioDeEncontros {
  enum Origem {
    PUBLICO,
    PRIVADO
  }

  /** Id novo é UUID; a versão SQL começa em 0, independentemente da versão do jogo no retrato. */
  void inserir(
      String id,
      Origem origem,
      String cenarioId,
      Optional<String> conviteResumo,
      RetratoGravado retrato);

  /** Versão com instantes explícitos do relógio compartilhado do app. */
  void inserir(
      String id,
      Origem origem,
      String cenarioId,
      Optional<String> conviteResumo,
      RetratoGravado retrato,
      Instant abertoEm,
      Optional<Instant> terminaEm);

  /** UPDATE por id+versaoLida; incrementa só a versão SQL, ou lança ConflitoDePersistencia. */
  void salvar(String id, long versaoLida, RetratoGravado novo);

  /** Aceite do convite privado: grava o novo estado, remove o convite e ativa o convidado. */
  void aceitarConvidado(
      String id, long versaoLida, RetratoGravado novo, ContaId convidado, Instant terminaEm);

  /**
   * Encerramento condicional: grava estado, limpa convite, marca término e libera participantes.
   */
  void encerrar(
      String id, long versaoLida, RetratoGravado novo, Instant encerradoEm, String motivo);

  /** Um participante ativo por conta no armazenamento novo; conflito é JA_EM_ENCONTRO. */
  void entrar(String id, ContaId conta, Assento assento);

  /** Desativa todas as participações do encontro, conservando o vínculo histórico. */
  void sairTodos(String id);

  /**
   * Remove todas as participações da conta excluída depois do encerramento dos encontros abertos.
   */
  void apagarParticipacaoDaConta(ContaId conta);

  /** Leitura sem gravação; devolve só as linhas com encerrado_em nulo. */
  List<EncontroGravado> abertos();

  /** Leitura por id UUID sem gravação; ids fora do formato UUID devolvem vazio. */
  Optional<EncontroGravado> porId(String id);

  /** Encontro aberto em que a conta participa ativamente; leitura sem gravação. */
  Optional<EncontroGravado> ativoDe(ContaId conta);

  /** Encontro aberto associado ao resumo do convite; leitura sem gravação. */
  Optional<EncontroGravado> porConvite(String conviteResumo);

  /** Encontros ainda abertos ligados à conta (ativos ou não); leitura sem gravação. */
  List<EncontroGravado> abertosDaConta(ContaId conta);
}
