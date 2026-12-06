package bipotheking.net.duora.moderacao;

import bipotheking.net.duora.notificacao.ProcessadorDeOutbox;
import bipotheking.net.duora.web.ArmazemDeImagens;
import bipotheking.net.duora.web.Variante;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Copia idempotente das imagens de evidência da categoria {@code encontro} para {@code moderacao}
 * fora da transação; se a origem já tiver sumido e a cópia não existir, marca o item como
 * indisponível sem falhar.
 */
@Component
class CopiaDeImagensDaEvidencia implements ProcessadorDeOutbox<CopiaDeImagensDaEvidencia.Carga> {

  static final String TIPO = "copiar-imagem-de-evidencia";
  static final String CATEGORIA_ORIGEM = "encontro";
  static final String CATEGORIA_DESTINO = "moderacao";

  record Carga(UUID denunciaId, UUID imagemId) {
    Carga {
      Objects.requireNonNull(denunciaId, "denunciaId");
      Objects.requireNonNull(imagemId, "imagemId");
    }
  }

  private final ArmazemDeImagens armazem;
  private final RepositorioDeEvidenciaDenuncia repositorio;
  private final TransactionTemplate transacao;

  CopiaDeImagensDaEvidencia(
      ArmazemDeImagens armazem,
      RepositorioDeEvidenciaDenuncia repositorio,
      TransactionTemplate transacao) {
    this.armazem = Objects.requireNonNull(armazem, "armazem");
    this.repositorio = Objects.requireNonNull(repositorio, "repositorio");
    this.transacao = Objects.requireNonNull(transacao, "transacao");
  }

  @Override
  public String tipo() {
    return TIPO;
  }

  @Override
  public Class<Carga> tipoDaCarga() {
    return Carga.class;
  }

  @Override
  public void processar(Carga carga, UUID idDaMensagem) {
    Objects.requireNonNull(carga, "carga");
    boolean copiada = armazem.copiar(CATEGORIA_ORIGEM, CATEGORIA_DESTINO, carga.imagemId());
    if (copiada) {
      return;
    }
    boolean jaPresenteNoDestino =
        armazem.ler(CATEGORIA_DESTINO, carga.imagemId(), Variante.NITIDA).isPresent()
            && armazem.ler(CATEGORIA_DESTINO, carga.imagemId(), Variante.BORRADA).isPresent();
    if (!jaPresenteNoDestino) {
      transacao.executeWithoutResult(
          _ -> repositorio.marcarImagemIndisponivel(carga.denunciaId(), carga.imagemId()));
    }
  }
}
