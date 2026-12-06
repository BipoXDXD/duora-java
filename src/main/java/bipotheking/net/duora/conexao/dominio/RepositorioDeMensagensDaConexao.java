package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conexao.LocalizacaoDeMensagemParaDenuncia;
import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistência e consultas autorizadas das mensagens pertencentes à conexão. */
public interface RepositorioDeMensagensDaConexao {

  /** Exige A do autor e C; a admissão global usa o relógio PostgreSQL e participa do rollback. */
  MensagemDaConexao inserirTexto(
      UUID id, UUID conexaoId, ContaId autor, String texto, Instant criadaEm);

  /** O comando da extensão confirma o encontro ativo sob suas guardas antes desta inserção. */
  MensagemDaConexao inserirConvite(
      UUID id, UUID conexaoId, ContaId autor, String encontroId, Instant criadaEm);

  Optional<MensagemDaConexao> porIdAutorizada(UUID id, UUID conexaoId, ContaId participante);

  /** Vínculo CONVITE autorizado atualmente; o autor é o criador esperado, nunca uma credencial. */
  Optional<MensagemDaConexao> porEncontroAutorizada(
      UUID conexaoId, String encontroId, ContaId participante);

  /** Recusa conexão sem acesso, inclusive quando o histórico está vazio. */
  List<MensagemDaConexao> ultimas(UUID conexaoId, ContaId participante, int limite);

  List<MensagemDaConexao> antes(
      UUID conexaoId, ContaId participante, long seqExclusivo, int limite);

  List<MensagemDaConexao> depois(
      UUID conexaoId, ContaId participante, long seqExclusivo, int limite);

  Optional<LocalizacaoDeMensagemParaDenuncia> localizarParaDenuncia(
      UUID mensagemId, ContaId participante, Instant limite);

  /** Exige A/R herdadas; trava C e relê a fonte depois do lock, sem veto por bloqueio. */
  Optional<MensagemDaConexao> porIdParaDenunciaParaAtualizar(
      UUID mensagemId, ContaId participante, Instant limite);

  Optional<MensagemDaConexao> porIdParaModeracao(UUID mensagemId, ContaId autor);

  List<MensagemDaConexao> ultimasDoAutorParaModeracao(UUID conexaoId, ContaId autor, int limite);
}
