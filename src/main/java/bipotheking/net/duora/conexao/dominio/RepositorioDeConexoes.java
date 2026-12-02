package bipotheking.net.duora.conexao.dominio;

import bipotheking.net.duora.conexao.Conexao;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.pareamento.ParDeContas;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Persistência das conexões mútuas entre pares. */
public interface RepositorioDeConexoes {

  UUID criarOuRetornarAtiva(
      UUID novoId, ParDeContas par, @Nullable UUID encontroId, Instant criadaEm);

  Optional<Conexao> ativaEntre(ParDeContas par);

  List<Conexao> ativasDe(ContaId conta);

  Optional<Conexao> ativaPorId(UUID id, ContaId participante);

  boolean desfazer(UUID id, ContaId quem, Instant agora);

  int desfazerTodasDaConta(ContaId conta, Instant agora);
}
