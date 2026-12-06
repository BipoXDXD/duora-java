package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conta.ConsultaDeContas;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.conta.Sessoes;
import bipotheking.net.duora.game.CatalogoDeCenarios;
import bipotheking.net.duora.game.Cenario;
import bipotheking.net.duora.moderacao.Bloqueios;
import bipotheking.net.duora.sala.HistoricoDeCenarios;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Leitura curta do próximo cenário, com conexão, contas e bloqueios atuais. */
@Service
public class ProximoPasso {

  private final Conexoes conexoes;
  private final ConsultasDaConexao consultas;
  private final ConsultaDeContas contas;
  private final Bloqueios bloqueios;
  private final HistoricoDeCenarios historico;
  private final CatalogoDeCenarios catalogo;
  private final Sessoes sessoes;
  private final TransactionTemplate transacao;

  ProximoPasso(
      Conexoes conexoes,
      ConsultasDaConexao consultas,
      ConsultaDeContas contas,
      Bloqueios bloqueios,
      HistoricoDeCenarios historico,
      CatalogoDeCenarios catalogo,
      Sessoes sessoes,
      TransactionTemplate transacao) {
    this.conexoes = conexoes;
    this.consultas = consultas;
    this.contas = contas;
    this.bloqueios = bloqueios;
    this.historico = historico;
    this.catalogo = catalogo;
    this.sessoes = sessoes;
    this.transacao = transacao;
  }

  public ProximoPassoVisao consultar(UUID conexaoId, SessaoAtiva sessao) {
    return Objects.requireNonNull(
        transacao.execute(_ -> {
          sessoes.conferir(sessao);
          return consultar(conexaoId, sessao.conta());
        }));
  }

  @Transactional(readOnly = true)
  public ProximoPassoVisao consultar(UUID conexaoId, ContaId participante) {
    Conexao conexao =
        conexoes
            .ativaPorId(conexaoId, participante)
            .orElseThrow(CodigoConexao.CONEXAO_INEXISTENTE::erro);
    var par = conexao.par();
    var atuais = contas.porIds(List.of(par.menor(), par.maior()));
    if (atuais.size() != 2
        || atuais.values().stream().anyMatch(conta -> !conta.ativa())
        || bloqueios.bloqueado(par.menor(), par.maior())
        || conexoes.ativaPorId(conexaoId, participante).isEmpty()) {
      throw CodigoConexao.CONEXAO_INEXISTENTE.erro();
    }
    var deA = historico.jogados(par.menor());
    var deB = historico.jogados(par.maior());
    String cenario =
        catalogo.sorteaveis().stream()
            .map(Cenario::id)
            .filter(id -> !deA.contains(id) && !deB.contains(id))
            .findFirst()
            .orElse(null);
    return new ProximoPassoVisao(
        cenario, consultas.lembrete(conexaoId, participante).map(Enum::name).orElse(null));
  }
}
