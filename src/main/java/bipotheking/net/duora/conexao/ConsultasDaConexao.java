package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.Lembrete;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.nucleo.Idioma;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Projeções privadas materializadas com a autorização atual da conexão. O {@code idioma} é o de
 * quem lê, para os textos fixos; o que a outra pessoa escreveu passa intacto.
 */
public interface ConsultasDaConexao {

  List<ConexaoResumo> listar(ContaId conta, boolean ocultas, Idioma idioma);

  Optional<PerfilDaConexao> perfil(UUID conexaoId, ContaId participante, Idioma idioma);

  Optional<Lembrete> lembrete(UUID conexaoId, ContaId participante);
}
