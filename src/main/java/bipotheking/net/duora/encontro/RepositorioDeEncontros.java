package bipotheking.net.duora.encontro;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.game.Assento;
import java.util.List;
import java.util.Optional;

/** Contrato da Task 3, ainda sem writer ativo. Mutações participam da transação do chamador. */
public interface RepositorioDeEncontros {
  enum Origem {
    PUBLICO,
    PRIVADO
  }

  /** Id novo é UUID; a versão SQL começa em0, independentemente da versão do jogo no retrato. */
  void inserir(
      String id,
      Origem origem,
      String cenarioId,
      Optional<String> conviteResumo,
      RetratoGravado retrato);

  /** UPDATE por id+versaoLida; incrementa só a versão SQL, ou lança ConflitoDePersistencia. */
  void salvar(String id, long versaoLida, RetratoGravado novo);

  /** Um participante ativo por conta no armazenamento novo; conflito é JA_EM_ENCONTRO. */
  void entrar(String id, ContaId conta, Assento assento);

  /** Desativa todas as participações do encontro, conservando o vínculo histórico. */
  void sairTodos(String id);

  /** Leitura sem gravação; devolve só as linhas com encerrado_em nulo. */
  List<EncontroGravado> abertos();
}
