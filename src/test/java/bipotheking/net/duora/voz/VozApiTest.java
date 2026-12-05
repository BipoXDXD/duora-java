package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(EncontrosDeTeste.class)
class VozApiTest extends BancoDeTeste {

  private static final String SDP_AUDIO =
      "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n";

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosDeTeste encontros;
  @Autowired private EntregaEspia espia;
  @Autowired private JsonMapper json;

  @BeforeEach
  void preparar() {
    espia.esquecer();
  }

  @Test
  void todasAsRotasExigemSessaoAutenticada() throws Exception {
    UUID chamada = UUID.randomUUID();
    UUID cliente = UUID.randomUUID();

    mvc.perform(
            post("/api/voz/chamadas")
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "contexto",
                            Map.of("tipo", "CONEXAO", "id", UUID.randomUUID().toString()),
                            "clienteId",
                            cliente))))
        .andExpect(status().isUnauthorized());

    mvc.perform(get("/api/voz/chamadas/atual").param("clienteId", cliente.toString()))
        .andExpect(status().isUnauthorized());
    mvc.perform(get("/api/voz/chamadas/{id}", chamada).param("clienteId", cliente.toString()))
        .andExpect(status().isUnauthorized());

    for (String acao : List.of("aceitar", "recusar", "encerrar", "batimento")) {
      mvc.perform(
              post("/api/voz/chamadas/{id}/" + acao, chamada)
                  .header(MesmaOrigem.CABECALHO, "1")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(json.writeValueAsString(Map.of("clienteId", cliente, "negociacao", 0))))
          .andExpect(status().isUnauthorized());
    }

    mvc.perform(
            post("/api/voz/chamadas/{id}/retomar", chamada)
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("clienteId", cliente, "substituir", true))))
        .andExpect(status().isUnauthorized());

    mvc.perform(
            put("/api/voz/chamadas/{id}/microfone", chamada)
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("clienteId", cliente, "negociacao", 0, "ligado", true))))
        .andExpect(status().isUnauthorized());

    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamada)
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "clienteId",
                            cliente,
                            "negociacao",
                            0,
                            "descricao",
                            Map.of("type", "offer", "sdp", SDP_AUDIO)))))
        .andExpect(status().isUnauthorized());

    mvc.perform(
            post("/api/voz/chamadas/{id}/credenciais", chamada)
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("clienteId", cliente, "negociacao", 0))))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void terceiroRecebe404SemContaIdESemEntregarSinal() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", java.time.LocalDate.of(1990, 5, 10));
    ContaDeTeste bia = contas.criar("Bia", java.time.LocalDate.of(1991, 6, 11));
    ContaDeTeste terceiro = contas.criarAtiva();
    UUID conexao = conectar(ana, bia);
    UUID clienteAna = UUID.randomUUID();
    UUID clienteTerceiro = UUID.randomUUID();

    JsonNode aberta = abrir(ana, "CONEXAO", conexao.toString(), clienteAna, 201);
    UUID chamadaId = UUID.fromString(aberta.get("chamadaId").asString());
    espia.esquecer();

    String corpoAbrirTerceiro =
        mvc.perform(
                post("/api/voz/chamadas")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(terceiro))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "contexto",
                                Map.of("tipo", "CONEXAO", "id", conexao.toString()),
                                "clienteId",
                                clienteTerceiro))))
            .andExpect(status().isNotFound())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertSemContaId(corpoAbrirTerceiro, ana, bia);

    String corpoGet =
        mvc.perform(
                get("/api/voz/chamadas/{id}", chamadaId)
                    .cookie(cookie(terceiro))
                    .param("clienteId", clienteTerceiro.toString()))
            .andExpect(status().isNotFound())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertSemContaId(corpoGet, ana, bia);

    for (String acao : List.of("aceitar", "recusar", "encerrar", "batimento")) {
      String corpo =
          mvc.perform(
                  post("/api/voz/chamadas/{id}/" + acao, chamadaId)
                      .header(MesmaOrigem.CABECALHO, "1")
                      .cookie(cookie(terceiro))
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(
                          json.writeValueAsString(
                              Map.of("clienteId", clienteTerceiro, "negociacao", 0))))
              .andExpect(status().isNotFound())
              .andReturn()
              .getResponse()
              .getContentAsString();
      assertSemContaId(corpo, ana, bia);
    }

    String corpoRetomar =
        mvc.perform(
                post("/api/voz/chamadas/{id}/retomar", chamadaId)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(terceiro))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of("clienteId", clienteTerceiro, "substituir", true))))
            .andExpect(status().isNotFound())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertSemContaId(corpoRetomar, ana, bia);

    String corpoMic =
        mvc.perform(
                put("/api/voz/chamadas/{id}/microfone", chamadaId)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(terceiro))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of("clienteId", clienteTerceiro, "negociacao", 0, "ligado", true))))
            .andExpect(status().isNotFound())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertSemContaId(corpoMic, ana, bia);

    String corpoSinal =
        mvc.perform(
                post("/api/voz/chamadas/{id}/sinal", chamadaId)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(terceiro))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "clienteId",
                                clienteTerceiro,
                                "negociacao",
                                0,
                                "descricao",
                                Map.of("type", "offer", "sdp", SDP_AUDIO)))))
            .andExpect(status().isNotFound())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertSemContaId(corpoSinal, ana, bia);

    String corpoCred =
        mvc.perform(
                post("/api/voz/chamadas/{id}/credenciais", chamadaId)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(terceiro))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of("clienteId", clienteTerceiro, "negociacao", 0))))
            .andExpect(status().isNotFound())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertSemContaId(corpoCred, ana, bia);

    assertThat(espia.efemeros()).isEmpty();
  }

  @Test
  void fluxoDeConexaoEAberturaIdempotenteGetRetomarMicrofoneECredenciaisNoStore() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", java.time.LocalDate.of(1990, 5, 10));
    ContaDeTeste bia = contas.criar("Bia", java.time.LocalDate.of(1991, 6, 11));
    UUID conexao = conectar(ana, bia);
    UUID clienteAna = UUID.randomUUID();
    UUID clienteBia = UUID.randomUUID();
    UUID segundoAparelhoBia = UUID.randomUUID();

    JsonNode primeira = abrir(ana, "CONEXAO", conexao.toString(), clienteAna, 201);
    UUID chamadaId = UUID.fromString(primeira.get("chamadaId").asString());
    assertThat(primeira.get("estado").asString()).isEqualTo("TOCANDO");
    assertThat(primeira.get("toqueAte").isNull()).isFalse();

    JsonNode repetida = abrir(ana, "CONEXAO", conexao.toString(), clienteAna, 200);
    assertThat(repetida.get("chamadaId").asString()).isEqualTo(chamadaId.toString());

    String atualBia =
        mvc.perform(
                get("/api/voz/chamadas/atual")
                    .cookie(cookie(bia))
                    .param("clienteId", clienteBia.toString()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode visaoAtualBia = json.readTree(atualBia);
    assertThat(visaoAtualBia.get("chamadaId").asString()).isEqualTo(chamadaId.toString());
    assertThat(visaoAtualBia.get("participacao").asString()).isEqualTo("AINDA_NAO_ENTROU");

    // Iniciador não pode aceitar a própria chamada.
    mvc.perform(
            post("/api/voz/chamadas/{id}/aceitar", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("clienteId", clienteAna, "negociacao", 0))))
        .andExpect(status().isUnprocessableContent());

    // Destinatário aceita -> ATIVA com negociação 1.
    String aceitaBody =
        mvc.perform(
                post("/api/voz/chamadas/{id}/aceitar", chamadaId)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(bia))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(Map.of("clienteId", clienteBia, "negociacao", 0))))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode aceita = json.readTree(aceitaBody);
    assertThat(aceita.get("estado").asString()).isEqualTo("ATIVA");
    long negociacao = aceita.get("negociacao").asLong();

    // Microfone -> 204 e refletido na leitura.
    mvc.perform(
            put("/api/voz/chamadas/{id}/microfone", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("clienteId", clienteBia, "negociacao", negociacao, "ligado", true))))
        .andExpect(status().isNoContent());

    JsonNode aposMic =
        json.readTree(
            mvc.perform(
                    get("/api/voz/chamadas/{id}", chamadaId)
                        .cookie(cookie(bia))
                        .param("clienteId", clienteBia.toString()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    assertThat(aposMic.get("meuMicrofone").asBoolean()).isTrue();

    // Credenciais -> 200 com Cache-Control: no-store.
    MvcResult credResult =
        mvc.perform(
                post("/api/voz/chamadas/{id}/credenciais", chamadaId)
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(bia))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of("clienteId", clienteBia, "negociacao", negociacao))))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(jsonPath("$.ttlSegundos").value(600))
            .andExpect(jsonPath("$.iceServers").isArray())
            .andReturn();
    assertSemContaId(credResult.getResponse().getContentAsString(), ana, bia);

    // Retomar sem substituir falha em conflito; substituir incrementa negociação e invalida a
    // velha.
    mvc.perform(
            post("/api/voz/chamadas/{id}/retomar", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("clienteId", segundoAparelhoBia, "substituir", false))))
        .andExpect(status().isConflict());

    JsonNode retomada =
        json.readTree(
            mvc.perform(
                    post("/api/voz/chamadas/{id}/retomar", chamadaId)
                        .header(MesmaOrigem.CABECALHO, "1")
                        .cookie(cookie(bia))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            json.writeValueAsString(
                                Map.of("clienteId", segundoAparelhoBia, "substituir", true))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    long novaNegociacao = retomada.get("negociacao").asLong();
    assertThat(novaNegociacao).isGreaterThan(negociacao);

    // Negociação velha no sinal -> 404 sem entrega.
    espia.esquecer();
    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "clienteId",
                            segundoAparelhoBia,
                            "negociacao",
                            negociacao,
                            "candidato",
                            Map.of(
                                "candidate",
                                "candidate:1 1 UDP 2122252543 192.0.2.1 5000 typ host")))))
        .andExpect(status().isNotFound());
    assertThat(espia.efemeros()).isEmpty();
  }

  @Test
  void sinalValidaLimitesSdpIceJsonEstritoESemVazamento() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", java.time.LocalDate.of(1990, 5, 10));
    ContaDeTeste bia = contas.criar("Bia", java.time.LocalDate.of(1991, 6, 11));
    String encontroId = encontros.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    UUID clienteAna = UUID.randomUUID();
    UUID clienteBia = UUID.randomUUID();

    JsonNode aberta = abrir(ana, "ENCONTRO", encontroId, clienteAna, 201);
    UUID chamadaId = UUID.fromString(aberta.get("chamadaId").asString());
    abrir(bia, "ENCONTRO", encontroId, clienteBia, 200);
    JsonNode atualAna =
        json.readTree(
            mvc.perform(
                    get("/api/voz/chamadas/{id}", chamadaId)
                        .cookie(cookie(ana))
                        .param("clienteId", clienteAna.toString()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    long neg = atualAna.get("negociacao").asLong();
    espia.esquecer();

    // Limite exato de 16.384 bytes no SDP é aceito -> 204.
    int faltaSdp = SinalDeVoz.MAX_SDP_BYTES - SDP_AUDIO.getBytes(StandardCharsets.UTF_8).length;
    String sdpLimite = SDP_AUDIO + "a=fmtp:111 " + "x".repeat(faltaSdp - "a=fmtp:111 ".length());
    assertThat(sdpLimite.getBytes(StandardCharsets.UTF_8).length).isEqualTo(16_384);

    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "clienteId",
                            clienteAna,
                            "negociacao",
                            neg,
                            "descricao",
                            Map.of("type", "offer", "sdp", sdpLimite)))))
        .andExpect(status().isNoContent());

    // 16.385 bytes -> 422 SDP_INVALIDO sem entrega.
    espia.esquecer();
    String sdpGrande = sdpLimite + "y";
    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "clienteId",
                            clienteAna,
                            "negociacao",
                            neg,
                            "descricao",
                            Map.of("type", "offer", "sdp", sdpGrande)))))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("SDP_INVALIDO"));

    // m=video, m=application, múltiplas seções m=audio -> 422 SDP_INVALIDO sem entrega.
    for (String ruim :
        List.of(
            SDP_AUDIO + "m=video 9 UDP/TLS/RTP/SAVPF 96\r\n",
            SDP_AUDIO + "m=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\n",
            SDP_AUDIO + "m=audio 11 UDP/TLS/RTP/SAVPF 111\r\n",
            "v=0\r\ns=-\r\n")) {
      mvc.perform(
              post("/api/voz/chamadas/{id}/sinal", chamadaId)
                  .header(MesmaOrigem.CABECALHO, "1")
                  .cookie(cookie(ana))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      json.writeValueAsString(
                          Map.of(
                              "clienteId",
                              clienteAna,
                              "negociacao",
                              neg,
                              "descricao",
                              Map.of("type", "answer", "sdp", ruim)))))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.codigo").value("SDP_INVALIDO"));
    }

    // ICE 1.024 bytes aceito; null aceito; 1.025 bytes -> 422 CANDIDATO_INVALIDO.
    String baseCandidate = "candidate:1 1 UDP 2122252543 192.0.2.1 5000 typ host ";
    String candidate1024 =
        baseCandidate
            + "x"
                .repeat(
                    SinalDeVoz.MAX_CANDIDATO_BYTES
                        - baseCandidate.getBytes(StandardCharsets.UTF_8).length);
    assertThat(candidate1024.getBytes(StandardCharsets.UTF_8).length).isEqualTo(1_024);
    String candExato =
        json.writeValueAsString(
            Map.of(
                "candidate",
                candidate1024,
                "sdpMid",
                "0",
                "sdpMLineIndex",
                0,
                "usernameFragment",
                "u"));

    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"clienteId":"%s","negociacao":%d,"candidato":%s}
                    """
                        .formatted(clienteAna, neg, candExato)))
        .andExpect(status().isNoContent());

    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"clienteId":"%s","negociacao":%d,"candidato":null}
                    """
                        .formatted(clienteAna, neg)))
        .andExpect(status().isNoContent());

    espia.esquecer();
    String candidate1025 = candidate1024 + "y";
    assertThat(candidate1025.getBytes(StandardCharsets.UTF_8).length).isEqualTo(1_025);
    String cand1025 =
        json.writeValueAsString(
            Map.of(
                "candidate",
                candidate1025,
                "sdpMid",
                "0",
                "sdpMLineIndex",
                0,
                "usernameFragment",
                "u"));
    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"clienteId":"%s","negociacao":%d,"candidato":%s}
                    """
                        .formatted(clienteAna, neg, cand1025)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("CANDIDATO_INVALIDO"));

    // JSON misto (descricao + candidato) e JSON sem sinal -> 422 sem entrega.
    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "clienteId",
                            clienteAna,
                            "negociacao",
                            neg,
                            "descricao",
                            Map.of("type", "offer", "sdp", SDP_AUDIO),
                            "candidato",
                            Map.of("candidate", "candidate:1 1 UDP 1 127.0.0.1 9 typ host")))))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("SINAL_INVALIDO"));

    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(Map.of("clienteId", clienteAna, "negociacao", neg))))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("SINAL_INVALIDO"));

    assertThat(espia.efemeros()).isEmpty();
  }

  @Test
  void cotasDeSinalECredenciaisAplicamLimitesPorConta() throws Exception {
    ContaDeTeste ana = contas.criar("Ana", java.time.LocalDate.of(1990, 5, 10));
    ContaDeTeste bia = contas.criar("Bia", java.time.LocalDate.of(1991, 6, 11));
    String encontroId = encontros.parear(ana, bia);
    mvc.perform(get("/api/encontro").cookie(cookie(ana))).andExpect(status().isOk());
    mvc.perform(get("/api/encontro").cookie(cookie(bia))).andExpect(status().isOk());
    UUID clienteAna = UUID.randomUUID();
    UUID clienteBia = UUID.randomUUID();

    // 1 abertura (consome 1 VOZ_SINAL)
    JsonNode aberta = abrir(ana, "ENCONTRO", encontroId, clienteAna, 201);
    UUID chamadaId = UUID.fromString(aberta.get("chamadaId").asString());
    abrir(bia, "ENCONTRO", encontroId, clienteBia, 200);
    long neg =
        json.readTree(
                mvc.perform(
                        get("/api/voz/chamadas/{id}", chamadaId)
                            .cookie(cookie(ana))
                            .param("clienteId", clienteAna.toString()))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString())
            .get("negociacao")
            .asLong();

    // +59 chamadas VOZ_SINAL (total 60) passam; a 61a falha com 429.
    for (int i = 0; i < 59; i++) {
      mvc.perform(
              post("/api/voz/chamadas/{id}/batimento", chamadaId)
                  .header(MesmaOrigem.CABECALHO, "1")
                  .cookie(cookie(ana))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      json.writeValueAsString(Map.of("clienteId", clienteAna, "negociacao", neg))))
          .andExpect(status().isOk());
    }
    mvc.perform(
            post("/api/voz/chamadas/{id}/sinal", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(ana))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of(
                            "clienteId",
                            clienteAna,
                            "negociacao",
                            neg,
                            "descricao",
                            Map.of("type", "offer", "sdp", SDP_AUDIO)))))
        .andExpect(status().isTooManyRequests());

    // VOZ_CREDENCIAIS: 20 passam para Bia; a 21a falha com 429.
    for (int i = 0; i < 20; i++) {
      mvc.perform(
              post("/api/voz/chamadas/{id}/credenciais", chamadaId)
                  .header(MesmaOrigem.CABECALHO, "1")
                  .cookie(cookie(bia))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      json.writeValueAsString(Map.of("clienteId", clienteBia, "negociacao", neg))))
          .andExpect(status().isOk());
    }
    mvc.perform(
            post("/api/voz/chamadas/{id}/credenciais", chamadaId)
                .header(MesmaOrigem.CABECALHO, "1")
                .cookie(cookie(bia))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(Map.of("clienteId", clienteBia, "negociacao", neg))))
        .andExpect(status().isTooManyRequests());
  }

  private JsonNode abrir(
      ContaDeTeste conta, String tipo, String id, UUID clienteId, int expectedStatus)
      throws Exception {
    String resposta =
        mvc.perform(
                post("/api/voz/chamadas")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .cookie(cookie(conta))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "contexto",
                                Map.of("tipo", tipo, "id", id),
                                "clienteId",
                                clienteId))))
            .andExpect(status().is(expectedStatus))
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(resposta);
  }

  private UUID conectar(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a.id(), b.id());
    jdbc.sql(
            "insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id, :menor, :maior, :agora)")
        .param("id", id)
        .param("menor", par.menor().valor())
        .param("maior", par.maior().valor())
        .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
    return id;
  }

  private static Cookie cookie(ContaDeTeste conta) {
    return new Cookie("duora_sessao", conta.cookie().substring("duora_sessao=".length()));
  }

  private static void assertSemContaId(String corpo, ContaDeTeste... contas) {
    for (ContaDeTeste c : contas) {
      assertThat(corpo).doesNotContain(c.id().valor().toString());
    }
  }
}
