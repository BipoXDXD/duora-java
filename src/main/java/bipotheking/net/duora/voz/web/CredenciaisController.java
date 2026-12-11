package bipotheking.net.duora.voz.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.voz.Chamadas;
import bipotheking.net.duora.voz.ConfiguracaoTurn;
import bipotheking.net.duora.voz.IceServers;
import bipotheking.net.duora.web.CodigoWeb;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Emissão sob demanda de credenciais TURN efêmeras com {@code Cache-Control: no-store}. */
@RestController
@RequestMapping("/api/voz/chamadas")
class CredenciaisController {

  private final Chamadas chamadas;
  private final boolean somenteRelay;

  CredenciaisController(Chamadas chamadas, ConfiguracaoTurn configuracao) {
    this.chamadas = Objects.requireNonNull(chamadas);
    this.somenteRelay = configuracao.somenteRelay();
  }

  record PedidoCredenciaisJson(@Nullable UUID clienteId, @Nullable Long negociacao) {}

  /** O Spring escreve o {@code toString} do corpo no log em DEBUG. */
  record ServidorIceJson(List<String> urls, String username, String credential) {
    @Override
    public String toString() {
      return "ServidorIceJson[urls=" + urls.size() + ", username=***, credential=***]";
    }
  }

  record RespostaCredenciaisJson(
      List<ServidorIceJson> iceServers, long ttlSegundos, boolean somenteRelay) {}

  @PostMapping("/{id}/credenciais")
  ResponseEntity<RespostaCredenciaisJson> emitir(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable("id") String id,
      @RequestBody PedidoCredenciaisJson corpo) {
    if (corpo.clienteId() == null || corpo.negociacao() == null || corpo.negociacao() < 0) {
      throw new ErroDeNegocio(CodigoWeb.REQUISICAO_INVALIDA, "Dados de credenciais inválidos.");
    }
    IceServers ice =
        chamadas.credenciais(
            ChamadasController.uuidChamada(id), sessao, corpo.clienteId(), corpo.negociacao());
    List<ServidorIceJson> servidores =
        ice.urls().isEmpty()
            ? List.of()
            : List.of(new ServidorIceJson(ice.urls(), ice.username(), ice.credential()));
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .body(new RespostaCredenciaisJson(servidores, ice.ttlSegundos(), somenteRelay));
  }
}
