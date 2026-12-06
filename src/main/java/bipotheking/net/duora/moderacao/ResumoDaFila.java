package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.DenunciasPublicas;
import bipotheking.net.duora.moderacao.RepositorioDeResumoDaFila.AgregadoDaFila;
import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import bipotheking.net.duora.perfil.FilaDeFotos;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consolida o estado agregado de todas as filas de moderação e seus prazos de SLA. */
@Service
public class ResumoDaFila {

  private final RepositorioDeResumoDaFila repositorio;
  private final FilaDeFotos filaDeFotos;
  private final DenunciasPublicas denunciasPublicas;
  private final PrazosDeModeracao prazos;
  private final Clock relogio;

  ResumoDaFila(
      RepositorioDeResumoDaFila repositorio,
      FilaDeFotos filaDeFotos,
      DenunciasPublicas denunciasPublicas,
      PrazosDeModeracao prazos,
      Clock relogio) {
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.filaDeFotos = Objects.requireNonNull(filaDeFotos, "filaDeFotos");
    this.denunciasPublicas = Objects.requireNonNull(denunciasPublicas, "denunciasPublicas");
    this.prazos = Objects.requireNonNull(prazos, "prazos");
    this.relogio = Objects.requireNonNull(relogio, "relogio");
  }

  @Transactional(readOnly = true)
  public EstadoDaFila agora() {
    Instant agora = relogio.instant();
    AgregadoDaFila agregado = repositorio.resumir(prazos, agora);
    int fotosPendentes = Math.toIntExact(filaDeFotos.contarPendentes());
    Optional<Instant> maisAntigaFoto = filaDeFotos.maisAntigaPendente();
    int denunciasPublicasPendentes = Math.toIntExact(denunciasPublicas.contarPendentes());
    Optional<Instant> maisAntigaDenunciaPublica = denunciasPublicas.maisAntigaPendente();

    Optional<Instant> proximoPrazoFoto = maisAntigaFoto.map(prazos::prazoDaFoto);
    int fotosVencidas = agregado.fotosVencidas();
    if (fotosVencidas == 0
        && proximoPrazoFoto.isPresent()
        && prazos.vencida(proximoPrazoFoto.get(), agora)) {
      fotosVencidas = 1;
    }

    int vencidas =
        agregado.vencidasInternas() + fotosVencidas + agregado.denunciasPublicasVencidas();
    Optional<Instant> maisAntigaPendente =
        menor(agregado.maisAntiga(), maisAntigaFoto, maisAntigaDenunciaPublica);
    Optional<Instant> proximoPrazo =
        menor(agregado.proximoPrazo(), proximoPrazoFoto, agregado.proximoPrazoDenunciaPublica());

    return new EstadoDaFila(
        agregado.p0Pendentes(),
        agregado.p1Pendentes(),
        agregado.p2Pendentes(),
        fotosPendentes,
        agregado.recursosPendentes(),
        denunciasPublicasPendentes,
        agregado.casosAbertos(),
        vencidas,
        maisAntigaPendente,
        proximoPrazo);
  }

  @SafeVarargs
  private static Optional<Instant> menor(Optional<Instant>... candidatos) {
    Instant resultado = null;
    for (Optional<Instant> candidato : candidatos) {
      if (candidato.isPresent()) {
        Instant valor = candidato.get();
        if (resultado == null || valor.isBefore(resultado)) {
          resultado = valor;
        }
      }
    }
    return Optional.ofNullable(resultado);
  }
}
