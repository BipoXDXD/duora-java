package bipotheking.net.duora.conta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.notificacao.MensagemDeEmail;
import bipotheking.net.duora.notificacao.infra.DespachanteDaOutbox;
import bipotheking.net.duora.notificacao.infra.EmailNoLog;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = "duora.cadastro.aberto=false")
class PortaoDeCadastroApiTest extends BancoDeTeste {

  private static final String MENSAGEM =
      "Enviamos um link para o seu e-mail. Ele vale por 15 minutos.";
  private static final String TOKEN_BOM = "token-do-widget";

  @Autowired private VerificacaoHumanaDeTeste verificacaoHumana;
  @Autowired private DespachanteDaOutbox despachante;
  @Autowired private EmailNoLog emailNoLog;
  @Autowired private ContasDeTeste contas;

  @BeforeEach
  void zerarVerificacaoHumana() {
    verificacaoHumana.zerar();
  }

  @Test
  void fechadoRespondeIgualENaoCriaLink() throws Exception {
    String email = UUID.randomUUID() + "@exemplo.com";

    entrar(email)
        .andExpect(status().isAccepted())
        .andExpect(content().json("{\"mensagem\":\"" + MENSAGEM + "\"}", JsonCompareMode.STRICT));
    despachante.despacharAgora();

    assertThat(linksDoEmail(email)).isZero();
    assertThat(emailNoLog.ultimaPara(email))
        .get()
        .satisfies(mensagem -> {
          assertThat(mensagem.assunto()).isEqualTo("Cadastro no Duora");
          assertThat(mensagem.texto())
              .isEqualTo(
                  "O cadastro do Duora ainda não abriu. Quando abrir, você poderá entrar com este"
                      + " e-mail.");
        });
  }

  @Test
  void fechadoDeixaContaExistenteEntrar() throws Exception {
    String email = UUID.randomUUID() + "@exemplo.com";
    contas.criarComEmail(EstadoConta.ATIVA, email, LocalDate.of(1995, 1, 1));

    entrar(email)
        .andExpect(status().isAccepted())
        .andExpect(content().json("{\"mensagem\":\"" + MENSAGEM + "\"}", JsonCompareMode.STRICT));
    despachante.despacharAgora();

    assertThat(linksDoEmail(email)).isOne();
    assertThat(emailNoLog.ultimaPara(email))
        .get()
        .extracting(MensagemDeEmail::texto)
        .asString()
        .contains("/entrar/confirmar#t=");
  }

  @Test
  void fechadoDeixaEmailDeTeste() throws Exception {
    String email = UUID.randomUUID() + "@teste.duora.invalid";

    entrar(email)
        .andExpect(status().isAccepted())
        .andExpect(content().json("{\"mensagem\":\"" + MENSAGEM + "\"}", JsonCompareMode.STRICT));
    despachante.despacharAgora();

    assertThat(linksDoEmail(email)).isOne();
    assertThat(emailNoLog.ultimaPara(email))
        .get()
        .extracting(MensagemDeEmail::texto)
        .asString()
        .contains("/entrar/confirmar#t=");
  }

  private ResultActions entrar(String email) throws Exception {
    return mvc.perform(
        post("/api/conta/entrar")
            .header(MesmaOrigem.CABECALHO, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"" + email + "\",\"tokenVerificacao\":\"" + TOKEN_BOM + "\"}"));
  }

  private int linksDoEmail(String email) {
    return jdbc.sql("select count(*) from link_de_entrada where email = :email")
        .param("email", email)
        .query(Integer.class)
        .single();
  }
}
