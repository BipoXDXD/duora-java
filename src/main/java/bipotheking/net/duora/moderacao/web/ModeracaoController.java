package bipotheking.net.duora.moderacao.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.moderacao.Bloqueios;
import bipotheking.net.duora.moderacao.ContextoDenuncia;
import bipotheking.net.duora.moderacao.Denuncias;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.TipoDeContextoDenuncia;
import bipotheking.net.duora.web.CodigoWeb;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints internos de denúncia e bloqueio com resolução do outro participante no servidor. */
@RestController
class ModeracaoController {

  private final Denuncias denuncias;
  private final Bloqueios bloqueios;

  ModeracaoController(Denuncias denuncias, Bloqueios bloqueios) {
    this.denuncias = denuncias;
    this.bloqueios = bloqueios;
  }

  record ContextoJson(@Nullable TipoDeContextoDenuncia tipo, @Nullable String id) {}

  record PedidoDenunciaJson(
      @Nullable MotivoDenuncia motivo, @Nullable String detalhe, @Nullable ContextoJson contexto) {
    @Override
    public String toString() {
      return "PedidoDenunciaJson[***]";
    }
  }

  record RespostaDenunciaJson(boolean registrada, String id) {}

  record PedidoBloqueioJson(@Nullable ContextoJson contexto) {}

  @PostMapping("/api/denuncias")
  @ResponseStatus(HttpStatus.CREATED)
  RespostaDenunciaJson denunciar(
      @ContaAtual SessaoAtiva sessao, @RequestBody PedidoDenunciaJson corpo) {
    if (corpo.motivo() == null) {
      throw CodigoWeb.corpoInvalido();
    }
    ContextoDenuncia contexto = contextoObrigatorio(corpo.contexto());
    UUID id = denuncias.denunciar(sessao, corpo.motivo(), corpo.detalhe(), contexto);
    return new RespostaDenunciaJson(true, id.toString());
  }

  @PostMapping("/api/bloqueios")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void bloquear(@ContaAtual SessaoAtiva sessao, @RequestBody PedidoBloqueioJson corpo) {
    ContextoDenuncia contexto = contextoObrigatorio(corpo.contexto());
    bloqueios.bloquearPorContexto(sessao, contexto);
  }

  private static ContextoDenuncia contextoObrigatorio(@Nullable ContextoJson contexto) {
    if (contexto == null
        || contexto.tipo() == null
        || contexto.id() == null
        || contexto.id().isBlank()) {
      throw CodigoWeb.corpoInvalido();
    }
    return new ContextoDenuncia(contexto.tipo(), contexto.id().strip());
  }
}
