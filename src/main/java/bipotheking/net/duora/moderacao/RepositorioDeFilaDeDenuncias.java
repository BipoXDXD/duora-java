package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.dominio.OrigemDenuncia;
import bipotheking.net.duora.moderacao.dominio.PrazosDeModeracao;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Consultas somente-leitura da fila administrativa e do detalhe unificado de denúncias. */
public interface RepositorioDeFilaDeDenuncias {

  record LinhaPendente(
      UUID id,
      MotivoDenuncia motivo,
      OrigemDenuncia origem,
      ContaId denunciado,
      TipoDeContextoDenuncia contextoTipo,
      Instant criadaEm) {}

  record LinhaDetalhe(
      UUID id,
      MotivoDenuncia motivo,
      OrigemDenuncia origem,
      Optional<String> detalhe,
      Optional<ContaId> denunciante,
      ContaId denunciado,
      TipoDeContextoDenuncia contextoTipo,
      Instant criadaEm,
      int outrasPendentesContraODenunciado,
      Optional<Integer> clipeDuracaoMs,
      Optional<ConteudoParaRevisao> evidencia) {}

  List<LinhaPendente> pendentes(PrazosDeModeracao prazos, int offset, int limite);

  Optional<LinhaDetalhe> detalhe(UUID id);

  boolean imagemPertenceADenuncia(UUID denunciaId, UUID imagemId);
}
