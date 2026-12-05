package bipotheking.net.duora.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Respostas reais do filtro: liberar voz nunca abre câmera ou caminhos apenas parecidos. */
@SpringBootTest
@AutoConfigureMockMvc
class CabecalhosDeVozTest {

  @Autowired private MockMvc mockMvc;

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/encontro",
        "/conexoes/3f2a9c1e-0000-4000-8000-000000000001",
        "/conexoes/3F2A9C1E-0000-4000-8000-000000000001"
      })
  void documentoExatoDeVozLiberaSoMicrofoneDaOrigem(String caminho) throws Exception {
    mockMvc
        .perform(get(caminho))
        .andExpect(status().isOk())
        .andExpect(forwardedUrl("/index.html"))
        .andExpect(
            header()
                .string("Permissions-Policy", "camera=(), microphone=(self), geolocation=(self)"))
        .andExpect(header().string("Cache-Control", "no-cache"));
  }

  @Test
  void queryDoDocumentoNaoMudaAPoliticaDoCaminho() throws Exception {
    mockMvc
        .perform(get("/encontro").queryParam("origem", "conversa"))
        .andExpect(
            header()
                .string("Permissions-Policy", "camera=(), microphone=(self), geolocation=(self)"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/",
        "/index.html",
        "/conta",
        "/encontro/",
        "/encontro.html",
        "/encontros",
        "/api/encontro",
        "/api/voz/chamadas",
        "/conexoes",
        "/conexoes/",
        "/conexoes/nao-e-uuid",
        "/conexoes/1-1-1-1-1",
        "/conexoes/3f2a9c1e000040008000000000000001",
        "/conexoes/3f2a9c1e-0000-4000-8000-000000000001/",
        "/conexoes/3f2a9c1e-0000-4000-8000-000000000001/perfil",
        "/conexoes/3f2a9c1e-0000-4000-8000-000000000001/extra",
        "/conexoes/3f2a9c1e-0000-4000-8000-000000000001x",
        "/conexoes/3f2a9c1e-0000-4000-8000-00000000000g",
        "/api/conexoes/3f2a9c1e-0000-4000-8000-000000000001"
      })
  void outrosCaminhosContinuamSemMicrofoneECamera(String caminho) throws Exception {
    assertThat(
            mockMvc
                .perform(get(caminho))
                .andReturn()
                .getResponse()
                .getHeaders("Permissions-Policy"))
        .containsExactly("camera=(), microphone=(), geolocation=(self)");
  }

  @Test
  void verificacaoMantemCameraPropriaSemMicrofone() throws Exception {
    mockMvc
        .perform(get("/verificacao"))
        .andExpect(
            header().string("Permissions-Policy", "camera=(self), microphone=(), geolocation=()"));
  }

  @Test
  void vozMantemCspRestritaEDemaisCabecalhos() throws Exception {
    var resposta = mockMvc.perform(get("/encontro")).andReturn().getResponse();

    assertThat(resposta.getHeaders("Permissions-Policy")).hasSize(1);
    assertThat(resposta.getHeader("Content-Security-Policy"))
        .contains("default-src 'self'", "object-src 'none'", "frame-ancestors 'none'")
        .doesNotContain("unsafe-", "amazonaws");
    assertThat(resposta.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(resposta.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
    assertThat(resposta.getHeader("Cross-Origin-Resource-Policy")).isEqualTo("same-origin");
  }
}
