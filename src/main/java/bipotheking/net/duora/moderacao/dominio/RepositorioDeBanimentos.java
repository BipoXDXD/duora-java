package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Persistência de banimentos e consultas auxiliares de moderação. */
public interface RepositorioDeBanimentos {

  record BanimentoAtivo(MotivoBanimento motivo, Optional<MotivoDenuncia> motivoDenuncia) {}

  void registrar(
      ContaId conta, MotivoBanimento motivo, Optional<UUID> denunciaId, ContaId admin, Instant em);

  int encerrarDenunciasPendentes(
      ContaId alvo, Optional<UUID> excetoDenuncia, ContaId admin, Instant agora);

  Optional<MotivoDenuncia> motivoDaDenuncia(UUID denunciaId);

  Optional<BanimentoAtivo> banimentoAtivoDe(ContaId conta);

  boolean possuiDenunciaPareceMenorAtiva(ContaId conta);

  void apagarDetalhesDasDenunciasFeitasPor(ContaId denunciante);
}
