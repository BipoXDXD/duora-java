package bipotheking.net.duora.conexao.infra;

import bipotheking.net.duora.retencao.Lotes;
import bipotheking.net.duora.retencao.PoliticaDeRetencao;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Primeiro fecha filas inválidas; os 30 dias contam do estado terminal, nunca da criação. */
@Component
class RetencaoDeAvisos implements PoliticaDeRetencao {
  private final CoordenacaoDeAvisosJpa coordenacao;

  RetencaoDeAvisos(CoordenacaoDeAvisosJpa coordenacao) {
    this.coordenacao = coordenacao;
  }

  @Override
  public String nome() {
    return "avisos-de-conversa";
  }

  @Override
  public Duration prazo() {
    return Duration.ofDays(30);
  }

  @Override
  public int expirar(Instant limite) {
    UUID depois = null;
    while (true) {
      List<UUID> lote = coordenacao.naoTerminaisDepois(depois, 1000);
      if (lote.isEmpty()) break;
      // Uma unidade A→C→D por intenção, sem acumular novas A depois de uma D anterior.
      lote.forEach(coordenacao::revisarParaRetencao);
      depois = lote.getLast();
    }
    Lotes.apagarAteAcabar(() -> coordenacao.apagarCoberturasResolvidas());
    Lotes.apagarAteAcabar(() ->
        coordenacao.apagarCotasAntigas(limite.atZone(CoordenacaoDeAvisosJpa.FUSO).toLocalDate()));
    return Lotes.apagarAteAcabar(() -> coordenacao.apagarTerminais(limite));
  }

  @Override
  public long tamanho() {
    return coordenacao.contarTerminais(coordenacao.agora().minus(prazo()));
  }
}
