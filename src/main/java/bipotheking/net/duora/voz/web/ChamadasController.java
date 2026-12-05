package bipotheking.net.duora.voz.web;

import bipotheking.net.duora.conta.ContaAtual;
import bipotheking.net.duora.conta.SessaoAtiva;
import bipotheking.net.duora.nucleo.ErroDeNegocio;
import bipotheking.net.duora.voz.Chamadas;
import bipotheking.net.duora.voz.CodigoVoz;
import bipotheking.net.duora.voz.ContextoDeVoz;
import bipotheking.net.duora.voz.SinalDeVoz;
import bipotheking.net.duora.voz.TipoDeContexto;
import bipotheking.net.duora.voz.VisaoDaChamada;
import bipotheking.net.duora.voz.dominio.AcaoDaChamada;
import bipotheking.net.duora.voz.dominio.RegrasDeChamada.Recusa;
import bipotheking.net.duora.web.CodigoWeb;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** API REST autenticada de ciclo de vida e sinalização WebRTC de chamadas de voz 1:1. */
@RestController
@RequestMapping("/api/voz/chamadas")
class ChamadasController {

  private static final Set<String> CHAVES_SINAL =
      Set.of("clienteId", "negociacao", "descricao", "candidato");
  private static final Set<String> CHAVES_DESCRICAO = Set.of("type", "sdp");
  private static final Set<String> CHAVES_CANDIDATO =
      Set.of("candidate", "sdpMid", "sdpMLineIndex", "usernameFragment");

  private final Chamadas chamadas;

  ChamadasController(Chamadas chamadas) {
    this.chamadas = Objects.requireNonNull(chamadas);
  }

  record ContextoJson(@Nullable TipoDeContexto tipo, @Nullable String id) {}

  record AbrirChamadaJson(@Nullable ContextoJson contexto, @Nullable UUID clienteId) {}

  record AcaoChamadaJson(@Nullable UUID clienteId, @Nullable Long negociacao) {}

  record RetomarChamadaJson(@Nullable UUID clienteId, @Nullable Boolean substituir) {}

  record MicrofoneJson(
      @Nullable UUID clienteId, @Nullable Long negociacao, @Nullable Boolean ligado) {}

  @PostMapping
  ResponseEntity<VisaoDaChamada> abrir(
      @ContaAtual SessaoAtiva sessao, @RequestBody AbrirChamadaJson corpo) {
    if (corpo.contexto() == null
        || corpo.contexto().tipo() == null
        || corpo.contexto().id() == null
        || corpo.contexto().id().isBlank()
        || corpo.clienteId() == null) {
      throw requisicaoInvalida();
    }
    var resultado =
        chamadas.abrirRegistrando(
            new ContextoDeVoz(corpo.contexto().tipo(), corpo.contexto().id()),
            sessao,
            corpo.clienteId());
    return ResponseEntity.status(resultado.criada() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(resultado.visao());
  }

  @GetMapping("/atual")
  VisaoDaChamada atual(
      @ContaAtual SessaoAtiva sessao, @RequestParam("clienteId") @Nullable String clienteId) {
    return chamadas
        .atual(sessao, uuidEntrada(clienteId))
        .orElseThrow(Recusa.CHAMADA_INEXISTENTE::erro);
  }

  @GetMapping("/{id}")
  VisaoDaChamada porId(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable("id") String id,
      @RequestParam("clienteId") @Nullable String clienteId) {
    return chamadas
        .porId(uuidChamada(id), sessao, uuidEntrada(clienteId))
        .orElseThrow(Recusa.CHAMADA_INEXISTENTE::erro);
  }

  @PostMapping("/{id}/aceitar")
  VisaoDaChamada aceitar(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable("id") String id,
      @RequestBody AcaoChamadaJson corpo) {
    return executarAcao(id, sessao, corpo, AcaoDaChamada.ACEITAR);
  }

  @PostMapping("/{id}/recusar")
  VisaoDaChamada recusar(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable("id") String id,
      @RequestBody AcaoChamadaJson corpo) {
    return executarAcao(id, sessao, corpo, AcaoDaChamada.RECUSAR);
  }

  @PostMapping("/{id}/encerrar")
  VisaoDaChamada encerrar(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable("id") String id,
      @RequestBody AcaoChamadaJson corpo) {
    return executarAcao(id, sessao, corpo, AcaoDaChamada.ENCERRAR);
  }

  @PostMapping("/{id}/batimento")
  VisaoDaChamada batimento(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable("id") String id,
      @RequestBody AcaoChamadaJson corpo) {
    return executarAcao(id, sessao, corpo, AcaoDaChamada.BATIMENTO);
  }

  @PostMapping("/{id}/retomar")
  VisaoDaChamada retomar(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable("id") String id,
      @RequestBody RetomarChamadaJson corpo) {
    if (corpo.clienteId() == null || corpo.substituir() == null) {
      throw requisicaoInvalida();
    }
    return chamadas.retomar(uuidChamada(id), sessao, corpo.clienteId(), corpo.substituir());
  }

  @PutMapping("/{id}/microfone")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void microfone(
      @ContaAtual SessaoAtiva sessao,
      @PathVariable("id") String id,
      @RequestBody MicrofoneJson corpo) {
    if (corpo.clienteId() == null
        || corpo.negociacao() == null
        || corpo.negociacao() < 0
        || corpo.ligado() == null) {
      throw requisicaoInvalida();
    }
    AcaoDaChamada acao =
        corpo.ligado() ? AcaoDaChamada.MICROFONE_LIGADO : AcaoDaChamada.MICROFONE_DESLIGADO;
    chamadas.atualizar(uuidChamada(id), sessao, corpo.clienteId(), corpo.negociacao(), acao);
  }

  @PostMapping("/{id}/sinal")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void sinal(
      @ContaAtual SessaoAtiva sessao, @PathVariable("id") String id, @RequestBody JsonNode corpo) {
    if (corpo == null || !corpo.isObject()) {
      throw CodigoVoz.SINAL_INVALIDO.erro();
    }
    for (String chave : corpo.propertyNames()) {
      if (!CHAVES_SINAL.contains(chave)) {
        throw CodigoVoz.SINAL_INVALIDO.erro();
      }
    }
    UUID clienteId = extrairClienteId(corpo);
    long negociacao = extrairNegociacao(corpo);
    SinalDeVoz sinal = extrairSinal(corpo);
    chamadas.sinalizar(uuidChamada(id), sessao, clienteId, negociacao, sinal);
  }

  private VisaoDaChamada executarAcao(
      String id, SessaoAtiva sessao, AcaoChamadaJson corpo, AcaoDaChamada acao) {
    if (corpo.clienteId() == null || corpo.negociacao() == null || corpo.negociacao() < 0) {
      throw requisicaoInvalida();
    }
    return chamadas.atualizar(uuidChamada(id), sessao, corpo.clienteId(), corpo.negociacao(), acao);
  }

  private static UUID extrairClienteId(JsonNode corpo) {
    JsonNode node = corpo.get("clienteId");
    if (node == null || !node.isString()) {
      throw CodigoVoz.SINAL_INVALIDO.erro();
    }
    try {
      return UUID.fromString(node.asString().strip());
    } catch (IllegalArgumentException e) {
      throw CodigoVoz.SINAL_INVALIDO.erro();
    }
  }

  private static long extrairNegociacao(JsonNode corpo) {
    JsonNode node = corpo.get("negociacao");
    if (node == null || !node.isIntegralNumber()) {
      throw CodigoVoz.SINAL_INVALIDO.erro();
    }
    long valor = node.asLong();
    if (valor < 0) {
      throw CodigoVoz.SINAL_INVALIDO.erro();
    }
    return valor;
  }

  private static SinalDeVoz extrairSinal(JsonNode corpo) {
    boolean temDescricao = corpo.has("descricao");
    boolean temCandidato = corpo.has("candidato");
    if (temDescricao == temCandidato) {
      throw CodigoVoz.SINAL_INVALIDO.erro();
    }
    if (temDescricao) {
      JsonNode desc = corpo.get("descricao");
      if (desc == null || !desc.isObject()) {
        throw CodigoVoz.SDP_INVALIDO.erro();
      }
      for (String chave : desc.propertyNames()) {
        if (!CHAVES_DESCRICAO.contains(chave)) {
          throw CodigoVoz.SDP_INVALIDO.erro();
        }
      }
      JsonNode type = desc.get("type");
      JsonNode sdp = desc.get("sdp");
      if (type == null || !type.isString() || sdp == null || !sdp.isString()) {
        throw CodigoVoz.SDP_INVALIDO.erro();
      }
      return new SinalDeVoz.Descricao(type.asString(), sdp.asString());
    }

    JsonNode cand = corpo.get("candidato");
    if (cand == null || cand.isNull()) {
      return new SinalDeVoz.Candidato(null);
    }
    if (!cand.isObject()) {
      throw CodigoVoz.CANDIDATO_INVALIDO.erro();
    }
    for (String chave : cand.propertyNames()) {
      if (!CHAVES_CANDIDATO.contains(chave)) {
        throw CodigoVoz.CANDIDATO_INVALIDO.erro();
      }
    }
    JsonNode candidate = cand.get("candidate");
    if (candidate == null || !candidate.isString()) {
      throw CodigoVoz.CANDIDATO_INVALIDO.erro();
    }
    String sdpMid = textoOpcional(cand.get("sdpMid"));
    Integer sdpMLineIndex = inteiroOpcional(cand.get("sdpMLineIndex"));
    String usernameFragment = textoOpcional(cand.get("usernameFragment"));
    return new SinalDeVoz.Candidato(
        new SinalDeVoz.CandidatoIce(candidate.asString(), sdpMid, sdpMLineIndex, usernameFragment));
  }

  private static @Nullable String textoOpcional(@Nullable JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isString()) {
      throw CodigoVoz.CANDIDATO_INVALIDO.erro();
    }
    return node.asString();
  }

  private static @Nullable Integer inteiroOpcional(@Nullable JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isIntegralNumber()) {
      throw CodigoVoz.CANDIDATO_INVALIDO.erro();
    }
    return node.asInt();
  }

  static UUID uuidChamada(String bruto) {
    try {
      return UUID.fromString(bruto);
    } catch (IllegalArgumentException e) {
      throw Recusa.CHAMADA_INEXISTENTE.erro();
    }
  }

  private static UUID uuidEntrada(@Nullable String bruto) {
    if (bruto == null || bruto.isBlank()) {
      throw requisicaoInvalida();
    }
    try {
      return UUID.fromString(bruto.strip());
    } catch (IllegalArgumentException e) {
      throw requisicaoInvalida();
    }
  }

  private static ErroDeNegocio requisicaoInvalida() {
    return new ErroDeNegocio(CodigoWeb.REQUISICAO_INVALIDA, "Dados de chamada inválidos.");
  }
}
