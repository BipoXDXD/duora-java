package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Consultas agregadas das filas de moderação e persistência de deduplicação de alertas. */
public interface RepositorioDeResumoDaFila {

  record AgregadoDaFila(
      int p0Pendentes,
      int p1Pendentes,
      int p2Pendentes,
      int recursosPendentes,
      int casosAbertos,
      int fotosVencidas,
      int denunciasPublicasVencidas,
      int vencidasInternas,
      Optional<Instant> maisAntiga,
      Optional<Instant> proximoPrazo,
      Optional<Instant> proximoPrazoDenunciaPublica) {

    public AgregadoDaFila {
      Objects.requireNonNull(maisAntiga, "maisAntiga");
      Objects.requireNonNull(proximoPrazo, "proximoPrazo");
      Objects.requireNonNull(proximoPrazoDenunciaPublica, "proximoPrazoDenunciaPublica");
    }
  }

  AgregadoDaFila resumir(PrazosDeModeracao prazos, Instant agora);

  Optional<Instant> ultimoAlerta(String motivo);

  boolean existeUrgenteCriadaApos(Optional<Instant> depoisDe);

  boolean registrarAlerta(Instant janela, String motivo, Instant enviadoEm);
}
