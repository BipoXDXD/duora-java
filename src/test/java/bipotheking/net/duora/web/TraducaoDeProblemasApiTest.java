package bipotheking.net.duora.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class TraducaoDeProblemasApiTest {

  private static final Cookie INGLES = new Cookie("idioma", "en");

  @Autowired private MockMvc mvc;

  @Test
  void recusaSaiNoIdiomaDoCookie() throws Exception {
    mvc.perform(get("/teste/erros/negocio").cookie(INGLES))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"))
        .andExpect(jsonPath("$.mensagem").value("Sign in to continue."))
        .andExpect(jsonPath("$.detail").value("Sign in to continue."));
  }

  @Test
  void semCookieContinuaEmPortugues() throws Exception {
    mvc.perform(get("/teste/erros/negocio"))
        .andExpect(jsonPath("$.mensagem").value("Entre para continuar."));
  }

  /** O que o próprio Spring MVC recusa passa pelo mesmo ponto. */
  @Test
  void recusaDoSpringTambemSaiEmIngles() throws Exception {
    mvc.perform(get("/teste/erros/cabecalho").cookie(INGLES))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.codigo").value("REQUISICAO_INVALIDA"))
        .andExpect(
            jsonPath("$.mensagem").value("The request was incomplete or had an invalid value."));
  }

  @Test
  void camposExtrasNaoMudamEMotivoLivrePassaIntacto() throws Exception {
    mvc.perform(get("/teste/erros/extras").cookie(INGLES))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.visao.fase").value("MONTANDO"))
        .andExpect(jsonPath("$.motivo").value("Texto livre da moderação."));
  }
}
