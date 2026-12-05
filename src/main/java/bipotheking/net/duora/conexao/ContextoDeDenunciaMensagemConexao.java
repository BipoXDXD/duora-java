package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDeMensagensDaConexao;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.CodigoModeracao;
import bipotheking.net.duora.moderacao.ContextoResolvido;
import bipotheking.net.duora.moderacao.EvidenciasDeMensagemConexao;
import bipotheking.net.duora.moderacao.ResolvedorDeContexto;
import bipotheking.net.duora.moderacao.SnapshotDeMensagem;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Localização preliminar sem texto; a fonte final trava C depois das guardas A/R da denúncia. */
@Component
class ContextoDeDenunciaMensagemConexao
    implements ResolvedorDeContexto, EvidenciasDeMensagemConexao.Fonte {

  private static final Duration RETENCAO = Duration.ofDays(30);
  private final RepositorioDeMensagensDaConexao mensagens;
  private final Clock relogio;

  ContextoDeDenunciaMensagemConexao(RepositorioDeMensagensDaConexao mensagens, Clock relogio) {
    this.mensagens = mensagens;
    this.relogio = relogio;
  }

  @Override
  public TipoDeContextoDenuncia tipo() {
    return TipoDeContextoDenuncia.MENSAGEM_CONEXAO;
  }

  @Override
  public Optional<ContextoResolvido> resolver(ContaId quem, String referencia) {
    try {
      return mensagens
          .localizarParaDenuncia(
              UUID.fromString(referencia), quem, relogio.instant().minus(RETENCAO))
          .map(localizacao -> new ContextoResolvido(localizacao.autor(), Optional.empty()));
    } catch (IllegalArgumentException _) {
      return Optional.empty();
    }
  }

  @Override
  public SnapshotDeMensagem preparar(ContaId denunciante, UUID mensagemId, Instant agora) {
    var mensagem =
        mensagens
            .porIdParaDenunciaParaAtualizar(mensagemId, denunciante, agora.minus(RETENCAO))
            .filter(m -> !m.autor().equals(denunciante))
            .orElseThrow(CodigoModeracao.CONTEXTO_INEXISTENTE::erro);
    return new SnapshotDeMensagem(
        mensagem.conexaoId(),
        mensagem.id(),
        mensagem.seq(),
        mensagem.tipo().name(),
        mensagem.texto(),
        mensagem.encontroId(),
        mensagem.criadaEm());
  }
}
