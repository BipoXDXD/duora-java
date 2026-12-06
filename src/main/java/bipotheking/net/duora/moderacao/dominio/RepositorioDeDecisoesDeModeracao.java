package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Leituras e atualizações administrativas auxiliares sobre denúncias, evidências e banimentos. */
public interface RepositorioDeDecisoesDeModeracao {

  record DenunciaParaDecisao(
      UUID id,
      ContaId denunciado,
      MotivoDenuncia motivo,
      SituacaoDenuncia situacao,
      TipoDeContextoDenuncia contextoTipo,
      String contextoRef) {}

  Optional<DenunciaParaDecisao> buscarDenuncia(UUID denunciaId);

  boolean resolverDenunciaPendente(
      UUID denunciaId, SituacaoDenuncia situacao, ContaId admin, Instant agora);

  boolean existeOutraPareceMenorPendente(ContaId denunciado);

  List<UUID> imagensDaEvidencia(UUID denunciaId);

  void marcarBanimentoRevertido(ContaId contaId, Instant agora);
}
