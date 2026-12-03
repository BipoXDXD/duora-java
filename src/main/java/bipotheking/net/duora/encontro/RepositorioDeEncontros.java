package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.game.Assento;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Contrato persistido V80. Mutações participam da transação do chamador. */
public interface RepositorioDeEncontros {
  enum Origem {
    PUBLICO,
    PRIVADO
  }

  /** Chegada e último contato persistidos em participante_encontro sem tocar em encontro. */
  record Presenca(Assento assento, Optional<Instant> chegouEm, Optional<Instant> ultimoContato) {
    public Presenca {
      Objects.requireNonNull(assento);
      Objects.requireNonNull(chegouEm);
      Objects.requireNonNull(ultimoContato);
    }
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

  /** Versão que grava também o convite reapresentável enquanto o convidado não entrou. */
  void inserir(
      String id,
      Origem origem,
      String cenarioId,
      Optional<String> conviteResumo,
      Optional<String> conviteValor,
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

  /** Registra chegada e heartbeat só em participante_encontro, sem alterar a linha de encontro. */
  void registrarPresenca(String id, ContaId conta, Instant agora);

  /** Presenças ativas do encontro; leitura sem gravação. */
  Map<Assento, Presenca> presencas(String id);

  /** Presenças registradas do encontro, inclusive após encerramento; leitura sem gravação. */
  Map<Assento, Presenca> historicoPresencas(String id);

  /** Desativa todas as participações do encontro, conservando o vínculo histórico. */
  void sairTodos(String id);

  /**
   * Remove todas as participações da conta excluída depois do encerramento e redação dos encontros.
   */
  void apagarParticipacaoDaConta(ContaId conta);

  /** Redige dados pessoais no jsonb de um encontro já encerrado, com checagem de versão. */
  void redigirEstado(String id, long versaoLida, RetratoGravado redigido);

  /** Leitura sem gravação; devolve só as linhas com encerrado_em nulo. */
  List<EncontroGravado> abertos();

  /** Leitura por id UUID sem gravação; ids fora do formato UUID devolvem vazio. */
  Optional<EncontroGravado> porId(String id);

  /** Encontro aberto em que a conta participa ativamente; leitura sem gravação. */
  Optional<EncontroGravado> ativoDe(ContaId conta);

  /**
   * Mesmo encontro que {@link #ativoDe(ContaId)}, com trava compartilhada {@code FOR SHARE} na
   * linha de {@code encontro} dentro da transação chamadora.
   */
  default Optional<EncontroGravado> ativoDeParaLeituraCompartilhada(ContaId conta) {
    return ativoDe(conta);
  }

  /** Encontro aberto associado ao resumo do convite; leitura sem gravação. */
  Optional<EncontroGravado> porConvite(String conviteResumo);

  /** Encontros ainda abertos ligados à conta (ativos ou não); leitura sem gravação. */
  List<EncontroGravado> abertosDaConta(ContaId conta);

  /** Encontros já encerrados vinculados à conta; leitura sem gravação. */
  List<EncontroGravado> encerradosDaConta(ContaId conta);

  /**
   * Indica se as duas contas dividem um encontro aberto ou encerrado a partir de {@code
   * limiteEncerramento} (inclusive); leitura sem gravação.
   */
  boolean existeEncontroAtivoOuRecente(ContaId uma, ContaId outra, Instant limiteEncerramento);

  /**
   * Indica se a conta participou de algum encontro encerrado a partir de {@code limiteEncerramento}
   * (inclusive); leitura sem gravação.
   */
  default boolean existeEncerradoRecente(ContaId conta, Instant limiteEncerramento) {
    return false;
  }
}
