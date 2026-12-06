package bipotheking.net.duora.moderacao.infra;

import bipotheking.net.duora.moderacao.ItemRevisado;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Codec Jackson para {@code evidencia_denuncia.itens} ({@code jsonb}). */
@Component
class ItensDeEvidenciaJson {

  private final JsonMapper json;

  ItensDeEvidenciaJson(JsonMapper json) {
    this.json = Objects.requireNonNull(json, "json");
  }

  String serializar(List<ItemRevisado> itens) {
    try {
      return json.writeValueAsString(Objects.requireNonNull(itens, "itens"));
    } catch (JacksonException erro) {
      throw new IllegalStateException("Não foi possível serializar itens da evidência", erro);
    }
  }

  List<ItemRevisado> ler(String carga) {
    try {
      ItemRevisado[] lidos = json.readValue(carga, ItemRevisado[].class);
      return lidos == null ? List.of() : Arrays.asList(lidos);
    } catch (JacksonException erro) {
      throw new IllegalStateException("Não foi possível ler itens da evidência", erro);
    }
  }
}
