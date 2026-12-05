package bipotheking.net.duora.conexao;

import bipotheking.net.duora.conexao.dominio.PendenciaDeConversa;
import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos;
import bipotheking.net.duora.notificacao.CoordenacaoDeAvisos.PendenciaDoAviso;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Agrupa conversas sem alterar a quota de conexões ou criar cobranças por pessoa. */
@Service
public class LembretesDeConversa {
  private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
  private final CoordenacaoDeAvisos coordenacao;

  public LembretesDeConversa(CoordenacaoDeAvisos coordenacao) {
    this.coordenacao = coordenacao;
  }

  public boolean reservarLembrete(
      ContaId destino, List<PendenciaDeConversa> pendencias, LocalDate dia, Instant agora) {
    return coordenacao.reservarLembrete(
        destino.valor(),
        pendencias.stream().map(p -> new PendenciaDoAviso(p.conexaoId(), p.id())).toList(),
        dia,
        agora);
  }

  public int prepararAgora() {
    Optional<java.util.UUID> depois = Optional.empty();
    int reservados = 0;
    while (true) {
      var lote = coordenacao.candidatosDeLembrete(depois, 100);
      if (lote.isEmpty()) break;
      for (var candidato : lote) {
        Instant agora = coordenacao.agora();
        if (coordenacao.reservarLembrete(
            candidato.destino(), candidato.pendencias(), agora.atZone(FUSO).toLocalDate(), agora))
          reservados++;
      }
      depois = Optional.of(lote.getLast().destino());
    }
    return reservados;
  }
}
