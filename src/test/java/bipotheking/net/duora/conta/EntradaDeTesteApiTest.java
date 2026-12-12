package bipotheking.net.duora.conta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.dominio.RepositorioDeAceites;
import bipotheking.net.duora.conta.dominio.RepositorioDeContas;
import bipotheking.net.duora.conta.dominio.RepositorioDeVerificacoes;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.LimiteDeTaxa;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(
    properties = {
      "duora.teste.habilitado=true",
      "duora.teste.segredo=" + EntradaDeTesteApiTest.SEGREDO
    })
@ExtendWith(OutputCaptureExtension.class)
class EntradaDeTesteApiTest extends BancoDeTeste {

  static final String SEGREDO = "segredo-super-forte-para-testes-etapa10-duora";
  private static final String SEGREDO_ERRADO = "segredo-errado-com-mais-de-trinta-e-dois-chars";

  @Autowired private DocumentosLegais documentos;

  @Test
  void desligadoNaoExponeRota() throws Exception {
    AplicacaoDesligada desligada = new AplicacaoDesligada();
    TestContextManager gerenciador = new TestContextManager(AplicacaoDesligada.class);
    gerenciador.beforeTestClass();
    try {
      gerenciador.prepareTestInstance(desligada);
      MockMvc mvcDesligado = desligada.mvc();
      assertThat(
              gerenciador
                  .getTestContext()
                  .getApplicationContext()
                  .getBeansOfType(EntradaDeTeste.class))
          .isEmpty();

      mvcDesligado
          .perform(
              post("/api/teste/sessao")
                  .header(MesmaOrigem.CABECALHO, "1")
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"email\":\"bot@teste.duora.invalid\"}"))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));

      ContaDeTeste ativa = desligada.contas().criarAtiva();
      mvcDesligado
          .perform(
              post("/api/teste/sessao")
                  .cookie(cookieDe(ativa.cookie()))
                  .header(MesmaOrigem.CABECALHO, "1")
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"email\":\"bot@teste.duora.invalid\"}"))
          .andExpect(status().isNotFound());
    } finally {
      gerenciador.afterTestClass();
    }
  }

  @Test
  void segredoErradoRecebe401() throws Exception {
    String email = emailDeTeste();

    mvc.perform(
            post("/api/teste/sessao")
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));

    mvc.perform(
            post("/api/teste/sessao")
                .header(MesmaOrigem.CABECALHO, "1")
                .header(HttpHeaders.AUTHORIZATION, "Basic dGVzdGU=")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));

    mvc.perform(
            post("/api/teste/sessao")
                .header(MesmaOrigem.CABECALHO, "1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO_ERRADO)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
  }

  @Test
  void emailRealRecebe422() throws Exception {
    mvc.perform(
            post("/api/teste/sessao")
                .header(MesmaOrigem.CABECALHO, "1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"ana@exemplo.com\"}"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("EMAIL_INVALIDO"));

    mvc.perform(
            post("/api/teste/sessao")
                .header(MesmaOrigem.CABECALHO, "1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"ana@real.duora.invalid\"}"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.codigo").value("EMAIL_INVALIDO"));
  }

  @Test
  void abreSessaoComCadastroConcluido() throws Exception {
    String email = emailDeTeste();

    MockHttpServletResponse resposta =
        mvc.perform(
                post("/api/teste/sessao")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\"}"))
            .andExpect(status().isOk())
            .andExpect(
                header()
                    .string(
                        HttpHeaders.SET_COOKIE,
                        allOf(
                            startsWith("duora_sessao="),
                            containsString("; HttpOnly"),
                            containsString("; Secure"),
                            containsString("; SameSite=Lax"),
                            containsString("; Path=/;"))))
            .andExpect(jsonPath("$.cadastroConcluido").value(true))
            .andExpect(jsonPath("$.verificada").value(true))
            .andReturn()
            .getResponse();

    String setCookie = resposta.getHeader(HttpHeaders.SET_COOKIE);
    assertThat(setCookie).isNotNull();
    Cookie cookie = cookieDe(setCookie.substring(0, setCookie.indexOf(';')));

    mvc.perform(get("/api/conta").cookie(cookie))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    "{\"estado\":\"ATIVA\",\"cadastroConcluido\":true,\"verificada\":true}",
                    JsonCompareMode.STRICT));

    UUID contaId =
        jdbc.sql("select id from conta where email = :email")
            .param("email", email)
            .query(UUID.class)
            .single();
    LocalDate nascimento =
        jdbc.sql("select data_nascimento from conta where id = :id")
            .param("id", contaId)
            .query(LocalDate.class)
            .single();
    assertThat(nascimento).isEqualTo(LocalDate.of(1995, 1, 1));
    assertThat(
            jdbc.sql(
                    "select versao from aceite_documento where conta_id = :id and documento = 'TERMOS'")
                .param("id", contaId)
                .query(String.class)
                .single())
        .isEqualTo(documentos.atual(DocumentoLegal.TERMOS, Idioma.PT).versao());
    assertThat(
            jdbc.sql(
                    "select versao from aceite_documento where conta_id = :id and documento ="
                        + " 'PRIVACIDADE'")
                .param("id", contaId)
                .query(String.class)
                .single())
        .isEqualTo(documentos.atual(DocumentoLegal.PRIVACIDADE, Idioma.PT).versao());
    assertThat(
            jdbc.sql("select count(*) from verificacao_idade where conta_id = :id")
                .param("id", contaId)
                .query(Integer.class)
                .single())
        .isOne();

    // Segunda chamada com o mesmo e-mail reaproveita a conta ativa existente.
    mvc.perform(
            post("/api/teste/sessao")
                .header(MesmaOrigem.CABECALHO, "1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"nascimento\":\"1992-07-15\"}"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.SET_COOKIE, startsWith("duora_sessao=")));
    assertThat(
            jdbc.sql("select count(*) from conta where email = :email")
                .param("email", email)
                .query(Integer.class)
                .single())
        .isOne();
  }

  @Test
  void contaDeTesteGuardaOIdiomaDoPedido() throws Exception {
    String email = emailDeTeste();

    mvc.perform(
            post("/api/teste/sessao")
                .header(MesmaOrigem.CABECALHO, "1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO)
                .cookie(new Cookie("idioma", "en"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
        .andExpect(status().isOk());

    assertThat(
            jdbc.sql("select idioma from conta where email = :email")
                .param("email", email)
                .query(String.class)
                .single())
        .isEqualTo("en");
    assertThat(
            jdbc.sql(
                    """
                    select resumo_sha256 from aceite_documento
                    where documento = 'TERMOS'
                      and conta_id = (select id from conta where email = :email)
                    """)
                .param("email", email)
                .query(String.class)
                .single())
        .isEqualTo(documentos.atual(DocumentoLegal.TERMOS, Idioma.EN).resumoSha256());
  }

  @Test
  void habilitadoComSegredoCurtoNaoSobe() {
    new ApplicationContextRunner()
        .withPropertyValues("duora.teste.habilitado=true", "duora.teste.segredo=curto-demais")
        .withBean(LimiteDeTaxa.class, () -> mock(LimiteDeTaxa.class))
        .withBean(RepositorioDeContas.class, () -> mock(RepositorioDeContas.class))
        .withBean(RepositorioDeAceites.class, () -> mock(RepositorioDeAceites.class))
        .withBean(RepositorioDeVerificacoes.class, () -> mock(RepositorioDeVerificacoes.class))
        .withBean(DocumentosLegais.class, () -> mock(DocumentosLegais.class))
        .withBean(Sessoes.class, () -> mock(Sessoes.class))
        .withBean(ContaIndisponivel.class, ContaIndisponivel::semMotivoEspecifico)
        .withBean(TransactionTemplate.class, () -> mock(TransactionTemplate.class))
        .withBean(Clock.class, Clock::systemUTC)
        .withUserConfiguration(EntradaDeTeste.class)
        .run(aplicacao ->
            assertThat(aplicacao)
                .getFailure()
                .rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32"));
  }

  @Test
  void segredoNaoApareceNoLog(CapturedOutput saida) throws Exception {
    String email = emailDeTeste();

    mvc.perform(
            post("/api/teste/sessao")
                .header(MesmaOrigem.CABECALHO, "1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
        .andExpect(status().isOk());

    mvc.perform(
            post("/api/teste/sessao")
                .header(MesmaOrigem.CABECALHO, "1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + SEGREDO_ERRADO)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
        .andExpect(status().isUnauthorized());

    String log = saida.getAll();
    assertThat(log).doesNotContain(SEGREDO).doesNotContain(SEGREDO_ERRADO).doesNotContain(email);
  }

  private static String emailDeTeste() {
    return "smoke-" + UUID.randomUUID() + "@teste.duora.invalid";
  }

  private static Cookie cookieDe(String parNomeValor) {
    String[] partes = parNomeValor.split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }

  static class AplicacaoDesligada extends BancoDeTeste {

    @Autowired private ContasDeTeste contas;

    MockMvc mvc() {
      return mvc;
    }

    ContasDeTeste contas() {
      return contas;
    }
  }
}
