package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.DecisaoRegistrada;
import bipotheking.net.duora.conexao.dominio.DesfechoDaDecisao;
import bipotheking.net.duora.conexao.dominio.JanelaDeDecisao;
import bipotheking.net.duora.conexao.dominio.RegrasDeDecisao;
import bipotheking.net.duora.conexao.dominio.RepositorioDeDecisoes;
import bipotheking.net.duora.conexao.dominio.Resposta;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.encontro.ConsultaDeEncontros;
import bipotheking.net.duora.pareamento.MotivoVeto;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.pareamento.VetosDePar;
import bipotheking.net.duora.sala.AberturaDeEncontro;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Converte em {@code NAO} automático as decisões pendentes após 24 h, vetando o par com {@link
 * MotivoVeto#SEM_DECISAO}.
 */
@Service
public class PrazoDeDecisao {

  private static final int TAMANHO_LOTE = 100;

  private final RepositorioDeDecisoes repositorio;
  private final ConsultaDeEncontros encontros;
  private final VetosDePar vetos;
  private final Clock relogio;
  private final TransactionTemplate transacao;
  private final AberturaDeEncontro abertura;

  PrazoDeDecisao(
      RepositorioDeDecisoes repositorio,
      ConsultaDeEncontros encontros,
      VetosDePar vetos,
      Clock relogio,
      TransactionTemplate transacao,
      AberturaDeEncontro abertura) {
    this.repositorio = repositorio;
    this.encontros = encontros;
    this.vetos = vetos;
    this.relogio = relogio;
    this.transacao = transacao;
    this.abertura = abertura;
  }

  public int executar() {
    Instant agora = relogio.instant();
    int total = 0;
    while (true) {
      List<UUID> vencidas = repositorio.janelasVencidas(agora, TAMANHO_LOTE);
      if (vencidas.isEmpty()) {
        return total;
      }
      for (UUID encontroId : vencidas) {
        total += processarEncontro(encontroId);
      }
      if (vencidas.size() < TAMANHO_LOTE) {
        return total;
      }
    }
  }

  private int processarEncontro(UUID encontroId) {
    Integer processado =
        transacao.execute(_ -> {
          abertura.travarEstado();
          repositorio.travarEncontro(encontroId);
          JanelaDeDecisao janela = repositorio.janela(encontroId).orElse(null);
          if (janela == null || janela.concluida() || relogio.instant().isBefore(janela.prazo())) {
            return 0;
          }
          ConsultaDeEncontros.EncontroResumo resumo =
              encontros.porId(encontroId.toString()).orElse(null);
          if (resumo == null || resumo.participantes().size() != 2) {
            repositorio.concluirJanela(encontroId);
            return 1;
          }
          for (ContaId participante : resumo.participantes()) {
            repositorio.registrar(encontroId, participante, Resposta.NAO, true, janela.prazo());
          }
          List<DecisaoRegistrada> todas = repositorio.doEncontro(encontroId);
          ContaId a = resumo.participantes().get(0);
          ContaId b = resumo.participantes().get(1);
          Map<ContaId, Resposta> mapa =
              todas.stream()
                  .collect(
                      Collectors.toMap(DecisaoRegistrada::contaId, DecisaoRegistrada::resposta));
          DesfechoDaDecisao desfecho =
              RegrasDeDecisao.desfecho(
                  Optional.ofNullable(mapa.get(a)), Optional.ofNullable(mapa.get(b)));
          if (desfecho == DesfechoDaDecisao.VETO) {
            boolean veioDoPrazo = todas.stream().anyMatch(DecisaoRegistrada::automatica);
            vetos.vetar(
                ParDeContas.de(a, b), veioDoPrazo ? MotivoVeto.SEM_DECISAO : MotivoVeto.NAO);
          }
          repositorio.concluirJanela(encontroId);
          return 1;
        });
    return processado == null ? 0 : processado;
  }
}
