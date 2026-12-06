package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.voz.AutorizacaoDeVoz;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.ParticipantesDaVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Autorização de voz para o contexto {@code CONEXAO} delegada ao módulo dono {@code conexao}. */
@Component
class AutorizacaoDeVozDaConexao implements AutorizacaoDeVoz {

  private final Conexoes conexoes;

  AutorizacaoDeVozDaConexao(Conexoes conexoes) {
    this.conexoes = Objects.requireNonNull(conexoes);
  }

  @Override
  public TipoDeContexto tipo() {
    return TipoDeContexto.CONEXAO;
  }

  @Override
  public Optional<ParticipantesDaVoz> participantesAtivos(ContextoDeVoz contexto, ContaId conta) {
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(conta, "conta");
    if (contexto.tipo() != TipoDeContexto.CONEXAO) {
      return Optional.empty();
    }
    return conexoes
        .ativaPorIdAutorizada(UUID.fromString(contexto.id()), conta)
        .map(conexao -> new ParticipantesDaVoz(conexao.par()));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public ParticipantesDaVoz exigirAtivoParaAtualizar(ContextoDeVoz contexto, ContaId conta) {
    Objects.requireNonNull(contexto, "contexto");
    Objects.requireNonNull(conta, "conta");
    if (contexto.tipo() != TipoDeContexto.CONEXAO) {
      throw CodigoConexao.CONEXAO_INEXISTENTE.erro();
    }
    Conexao conexao = conexoes.exigirAtivaParaAtualizar(UUID.fromString(contexto.id()), conta);
    return new ParticipantesDaVoz(conexao.par());
  }
}
