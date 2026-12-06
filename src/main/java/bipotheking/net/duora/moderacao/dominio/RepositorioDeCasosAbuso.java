package bipotheking.net.duora.moderacao.dominio;

import bipotheking.net.duora.conta.ContaId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Persistência dos casos manuais de abuso infantil ({@code V125}). */
public interface RepositorioDeCasosAbuso {

  record CasoDeAbusoRegistro(
      UUID id,
      UUID imagemId,
      OrigemCasoAbuso origem,
      @Nullable ContaId contaSuspeita,
      @Nullable UUID denunciaId,
      String categoriaArmazem,
      @Nullable String protocolo,
      @Nullable Instant reportadoEm,
      @Nullable Instant materialApagadoEm,
      Instant criadoEm) {}

  void travarImagem(UUID imagemId);

  Optional<UUID> idPorImagem(UUID imagemId);

  void inserir(
      UUID id,
      UUID imagemId,
      OrigemCasoAbuso origem,
      @Nullable ContaId contaSuspeita,
      @Nullable UUID denunciaId,
      String categoriaArmazem,
      Instant criadoEm,
      ContaId criadoPor);

  Optional<CasoDeAbusoRegistro> porId(UUID id);

  boolean registrarReporte(UUID id, String protocolo, ContaId admin, Instant agora);

  boolean marcarMaterialApagado(UUID id, ContaId admin, Instant agora);

  List<CasoDeAbusoRegistro> pendentes(int offset, int limite);

  Optional<String> apelidoDaConta(ContaId contaId);
}
