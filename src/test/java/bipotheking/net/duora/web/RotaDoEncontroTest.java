package bipotheking.net.duora.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** A navegação direta do par chega ao boot do cliente, sem depender da página anterior. */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = RotaDoEncontroTest.Config.class)
class RotaDoEncontroTest {

  @Configuration(proxyBeanMethods = false)
  @EnableWebMvc
  @Import(RotasDoSpa.class)
  static class Config {}

  @Autowired private WebApplicationContext contexto;
  private MockMvc mvc;

  @BeforeEach
  void preparar() {
    mvc =
        MockMvcBuilders.webAppContextSetup(contexto)
            .addFilters(new CabecalhosDeSeguranca())
            .build();
  }

  @Test
  void abrirEncontroDiretamenteEntregaOCliente() throws Exception {
    mvc.perform(get("/encontro"))
        .andExpect(status().isOk())
        .andExpect(forwardedUrl("/index.html"))
        .andExpect(header().string("Cache-Control", "no-cache"))
        .andExpect(header().string("Content-Security-Policy", CabecalhosDeSeguranca.CSP));
  }

  @Test
  void rotaVizinhaDesconhecidaPermanece404() throws Exception {
    mvc.perform(get("/encontro/nao-existe")).andExpect(status().isNotFound());
  }
}
