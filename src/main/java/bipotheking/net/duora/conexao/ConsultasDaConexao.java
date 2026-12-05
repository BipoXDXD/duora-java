package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.Lembrete;
import bipotheking.net.duora.conta.ContaId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Projeções privadas materializadas com a autorização atual da conexão. */
public interface ConsultasDaConexao {

  List<ConexaoResumo> listar(ContaId conta, boolean ocultas);

  Optional<PerfilDaConexao> perfil(UUID conexaoId, ContaId participante);

  Optional<Lembrete> lembrete(UUID conexaoId, ContaId participante);
}
