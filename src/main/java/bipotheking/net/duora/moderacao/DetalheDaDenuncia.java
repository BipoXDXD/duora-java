package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.moderacao.dominio.Severidade;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Visão administrativa completa de uma denúncia e sua evidência unificada. */
public record DetalheDaDenuncia(
    UUID id,
    MotivoDenuncia motivo,
    Severidade severidade,
    String origem,
    Optional<String> detalhe,
    String denunciadoApelido,
    Optional<String> denunciadoFotoBorrada,
    String denuncianteApelido,
    EstadoConta situacaoDoDenunciado,
    int outrasPendentesContraODenunciado,
    Instant criadaEm,
    Instant prazo,
    boolean vencida,
    Optional<Integer> clipeDuracaoMs,
    ConteudoParaRevisao conteudo) {

  public DetalheDaDenuncia {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(motivo, "motivo");
    Objects.requireNonNull(severidade, "severidade");
    Objects.requireNonNull(origem, "origem");
    Objects.requireNonNull(detalhe, "detalhe");
    Objects.requireNonNull(denunciadoApelido, "denunciadoApelido");
    Objects.requireNonNull(denunciadoFotoBorrada, "denunciadoFotoBorrada");
    Objects.requireNonNull(denuncianteApelido, "denuncianteApelido");
    Objects.requireNonNull(situacaoDoDenunciado, "situacaoDoDenunciado");
    Objects.requireNonNull(criadaEm, "criadaEm");
    Objects.requireNonNull(prazo, "prazo");
    Objects.requireNonNull(clipeDuracaoMs, "clipeDuracaoMs");
    Objects.requireNonNull(conteudo, "conteudo");
  }
}
