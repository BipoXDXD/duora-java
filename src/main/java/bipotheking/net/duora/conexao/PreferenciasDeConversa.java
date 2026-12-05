package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.RepositorioDePreferenciasDeConversa;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.eventos.CanalDeEventos;
import bipotheking.net.duora.eventos.Envio;
import bipotheking.net.duora.eventos.Evento;
import bipotheking.net.duora.sala.GuardasDeContas;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Preferências privadas sob as mesmas guardas de autorização dos demais escritores. */
@Service
public class PreferenciasDeConversa {

  private final RepositorioDePreferenciasDeConversa preferencias;
  private final Conexoes conexoes;
  private final GuardasDeContas guardas;
  private final Sessoes sessoes;
  private final CanalDeEventos eventos;
  private final Clock relogio;
  private final TransactionTemplate transacao;

  PreferenciasDeConversa(
      RepositorioDePreferenciasDeConversa preferencias,
      Conexoes conexoes,
      GuardasDeContas guardas,
      Sessoes sessoes,
      CanalDeEventos eventos,
      Clock relogio,
      TransactionTemplate transacao) {
    this.preferencias = preferencias;
    this.conexoes = conexoes;
    this.guardas = guardas;
    this.sessoes = sessoes;
    this.eventos = eventos;
    this.relogio = relogio;
    this.transacao = transacao;
  }

  public void ocultar(UUID conexaoId, SessaoAtiva sessao, boolean oculta) {
    alterar(
        conexaoId,
        sessao,
        () -> preferencias.ocultar(conexaoId, sessao.conta(), oculta, relogio.instant()));
  }

  public void avisos(UUID conexaoId, SessaoAtiva sessao, boolean ativos) {
    alterar(conexaoId, sessao, () -> preferencias.avisos(conexaoId, sessao.conta(), ativos));
  }

  private void alterar(UUID conexaoId, SessaoAtiva sessao, Runnable gravar) {
    Objects.requireNonNull(conexaoId, "conexaoId");
    Objects.requireNonNull(sessao, "sessao");
    transacao.executeWithoutResult(_ -> {
      Conexao preliminar =
          conexoes
              .ativaPorId(conexaoId, sessao.conta())
              .orElseThrow(CodigoConexao.CONEXAO_INEXISTENTE::erro);
      guardas.travar(List.of(preliminar.par().menor(), preliminar.par().maior()));
      conexoes.exigirAtivaParaAtualizar(conexaoId, sessao.conta());
      sessoes.conferir(sessao);
      gravar.run();
      eventos.publicar(
          List.of(
              new Envio(
                  sessao.conta(),
                  new Evento("conexao.preferencias", Map.of("conexaoId", conexaoId)))));
    });
  }
}
