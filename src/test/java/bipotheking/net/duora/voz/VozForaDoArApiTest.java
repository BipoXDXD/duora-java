package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Produção sem os segredos montados: exige relay e não há provedor. */
@TestPropertySource(properties = {"duora.turn.somente-relay=true", "duora.turn.provedor=nenhum"})
class VozForaDoArApiTest extends VozApiBase {

  private static final String MENSAGEM =
      "A voz está fora do ar agora. Vocês podem continuar pelo chat.";

  @Test
  void abrirDevolve503SemAvisarAOutraPessoa() throws Exception {
    ContaDeTeste ana = ana();
    UUID conexao = conectar(ana, bia());

    pedirAbertura(ana, "CONEXAO", conexao.toString(), UUID.randomUUID())
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.codigo").value("VOZ_FORA_DO_AR"))
        .andExpect(jsonPath("$.mensagem").value(MENSAGEM));

    assertThat(contar("chamada_voz")).isZero();
    assertThat(contar("evento_conta")).isZero();
    assertThat(contar("aviso_conversa_intencao")).isZero();
    assertThat(espia.acordadas()).isEmpty();
    assertThat(espia.efemeros()).isEmpty();
  }

  @Test
  void credenciaisDevolvem503SemServidorDireto() throws Exception {
    postar(
            ana(),
            "/api/voz/chamadas/" + UUID.randomUUID() + "/credenciais",
            Map.of("clienteId", UUID.randomUUID(), "negociacao", 1))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.codigo").value("VOZ_FORA_DO_AR"))
        .andExpect(jsonPath("$.iceServers").doesNotExist());
  }

  private long contar(String tabela) {
    return jdbc.sql("select count(*) from " + tabela).query(Long.class).single();
  }
}
