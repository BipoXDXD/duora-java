package bipotheking.net.duora.perfil;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conexao.Conexoes;
import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.eventos.EntregaEspia;
import bipotheking.net.duora.moderacao.Bloqueios;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.EncontrosDeTeste;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.Variante;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.hamcrest.Matcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;

/**
 * {@code GET /api/fotos/{id}/{nitida|borrada}}: sem permissão responde o mesmo 404 da foto que não
 * existe. O {@code instance} do problem+json ecoa o caminho pedido, então os corpos são comparados
 * sem ele.
 */
@Import(EncontrosDeTeste.class)
class AcessoAFotoApiTest extends BancoDeTeste {

  private static final String WEBP = "image/webp";

  @Autowired private ContasDeTeste contas;
  @Autowired private FotosDeTeste fotosDeTeste;
  @Autowired private FotosDoPerfil fotos;
  @Autowired private EncontrosDeTeste encontros;
  @Autowired private EntregaEspia entrega;
  @Autowired private Conexoes conexoes;
  @Autowired private Bloqueios bloqueios;

  @BeforeEach
  void prepararFixture() {
    entrega.esquecer();
  }

  @Test
  void titularVeAPendenteNitida() throws Exception {
    ContaDeTeste titular = contas.criarAtiva();
    FotoId foto = fotosDeTeste.enviar(titular.id());

    byte[] corpo =
        pedir(titular, UrlDaFoto.de(foto, Variante.NITIDA))
            .andExpect(status().isOk())
            .andExpect(content().contentType(WEBP))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    assertThat(new String(Arrays.copyOf(corpo, 4), StandardCharsets.US_ASCII)).isEqualTo("RIFF");
  }

  @Test
  void parEEstranhoNaoVeemPendente() throws Exception {
    ContaDeTeste titular = contas.criar("Titular", LocalDate.of(1990, 5, 10));
    ContaDeTeste par = contas.criar("Par", LocalDate.of(1990, 5, 10));
    ContaDeTeste estranho = contas.criarAtiva();
    FotoId foto = fotosDeTeste.enviar(titular.id());
    encontros.parear(titular, par);

    pedir(par, UrlDaFoto.de(foto, Variante.BORRADA))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FOTO_INEXISTENTE"));
    pedir(estranho, UrlDaFoto.de(foto, Variante.BORRADA))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FOTO_INEXISTENTE"));
  }

  @Test
  void parVeSoABorradaDaAprovadaEEstranhoRecebe404() throws Exception {
    ContaDeTeste titular = contas.criar("Titular", LocalDate.of(1990, 5, 10));
    ContaDeTeste par = contas.criar("Par", LocalDate.of(1990, 5, 10));
    ContaDeTeste estranho = contas.criarAtiva();
    FotoId foto = fotosDeTeste.enviarAprovada(titular.id());
    encontros.parear(titular, par);

    pedir(par, UrlDaFoto.de(foto, Variante.BORRADA))
        .andExpect(status().isOk())
        .andExpect(content().contentType(WEBP));

    pedir(par, UrlDaFoto.de(foto, Variante.NITIDA))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FOTO_INEXISTENTE"))
        .andExpect(jsonPath("$.mensagem").value(semOId(foto)))
        .andExpect(jsonPath("$.detail").value(semOId(foto)))
        .andExpect(jsonPath("$.title").value(semOId(foto)));

    pedir(estranho, UrlDaFoto.de(foto, Variante.BORRADA))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FOTO_INEXISTENTE"));
    pedir(estranho, UrlDaFoto.de(foto, Variante.NITIDA))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FOTO_INEXISTENTE"));
  }

  @Test
  void idInexistenteEProibidoRespondemIgual() throws Exception {
    ContaDeTeste titular = contas.criarAtiva();
    ContaDeTeste terceiro = contas.criarAtiva();
    FotoId proibida = fotosDeTeste.enviar(titular.id());
    FotoId inexistente = new FotoId(UUID.randomUUID());

    MockHttpServletResponse deProibida =
        resposta(pedir(terceiro, UrlDaFoto.de(proibida, Variante.NITIDA)));
    MockHttpServletResponse deInexistente =
        resposta(pedir(terceiro, UrlDaFoto.de(inexistente, Variante.NITIDA)));

    assertThat(deProibida.getStatus()).isEqualTo(404);
    assertThat(deProibida.getStatus()).isEqualTo(deInexistente.getStatus());
    assertThat(deProibida.getContentType()).isEqualTo(deInexistente.getContentType());
    assertThat(semInstance(deProibida)).isEqualTo(semInstance(deInexistente));
  }

  @Test
  void fotoNovaNaoDerrubaAAprovada() {
    ContaDeTeste titular = contas.criarAtiva();
    FotoId aprovada = fotosDeTeste.enviarAprovada(titular.id());
    fotosDeTeste.enviar(titular.id());

    assertThat(fotos.urlDaAprovada(titular.id(), Variante.BORRADA))
        .isEqualTo(Optional.of(UrlDaFoto.de(aprovada, Variante.BORRADA)));
  }

  @Test
  void nitidaSemCache() throws Exception {
    ContaDeTeste titular = contas.criarAtiva();
    FotoId foto = fotosDeTeste.enviarAprovada(titular.id());

    MockHttpServletResponse resposta =
        resposta(pedir(titular, UrlDaFoto.de(foto, Variante.NITIDA)).andExpect(status().isOk()));

    assertThat(resposta.getHeaders(HttpHeaders.CACHE_CONTROL)).containsExactly("private, no-store");
  }

  @ParameterizedTest
  @ValueSource(strings = {"desfeita", "bloqueada", "SUSPENSA", "BANIDA"})
  void fotoNitidaRevogada404(String motivo) throws Exception {
    ContaDeTeste titular = contas.criar("Titular", LocalDate.of(1990, 5, 10));
    ContaDeTeste par = contas.criar("Par", LocalDate.of(1990, 5, 10));
    FotoId foto = fotosDeTeste.enviarAprovada(titular.id());
    UUID conexao = inserirConexao(titular, par);
    String urlGuardada = UrlDaFoto.de(foto, Variante.NITIDA);
    MockHttpServletResponse permitida =
        resposta(pedir(par, urlGuardada).andExpect(status().isOk()));
    assertThat(permitida.getHeaders(HttpHeaders.CACHE_CONTROL))
        .containsExactly("private, no-store");

    switch (motivo) {
      case "desfeita" -> conexoes.desfazer(conexao, titular.id());
      case "bloqueada" -> bloqueios.bloquear(titular.id(), par.id());
      default ->
          jdbc.sql("update conta set estado = :estado where id = :conta")
              .param("estado", motivo)
              .param("conta", titular.id().valor())
              .update();
    }

    pedir(par, urlGuardada)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FOTO_INEXISTENTE"));
    if (motivo.equals("desfeita") || motivo.equals("bloqueada")) {
      pedir(titular, urlGuardada).andExpect(status().isOk());
    }
  }

  @Test
  void conexaoNaoLiberaFotoPendente() throws Exception {
    ContaDeTeste titular = contas.criarAtiva();
    ContaDeTeste par = contas.criarAtiva();
    FotoId foto = fotosDeTeste.enviar(titular.id());
    inserirConexao(titular, par);

    pedir(par, UrlDaFoto.de(foto, Variante.NITIDA))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FOTO_INEXISTENTE"));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void bloqueioDiretoImpedeNitidaSemDependerDaRevogacao(boolean invertido) throws Exception {
    ContaDeTeste titular = contas.criarAtiva();
    ContaDeTeste par = contas.criarAtiva();
    FotoId foto = fotosDeTeste.enviarAprovada(titular.id());
    UUID conexao = inserirConexao(titular, par);
    jdbc.sql("insert into bloqueio (quem, alvo, criado_em) values (:quem,:alvo,:em)")
        .param("quem", (invertido ? titular : par).id().valor())
        .param("alvo", (invertido ? par : titular).id().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();

    assertThat(conexoes.ativaPorId(conexao, par.id())).isPresent();
    pedir(par, UrlDaFoto.de(foto, Variante.NITIDA))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.codigo").value("FOTO_INEXISTENTE"));
  }

  private UUID inserirConexao(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(a.id(), b.id());
    jdbc.sql("insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id,:a,:b,:em)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
    return id;
  }

  @Test
  void borradaComCachePrivado() throws Exception {
    ContaDeTeste titular = contas.criar("Titular", LocalDate.of(1990, 5, 10));
    ContaDeTeste par = contas.criar("Par", LocalDate.of(1990, 5, 10));
    FotoId foto = fotosDeTeste.enviarAprovada(titular.id());
    encontros.parear(titular, par);

    MockHttpServletResponse resposta =
        resposta(pedir(par, UrlDaFoto.de(foto, Variante.BORRADA)).andExpect(status().isOk()));

    assertThat(resposta.getHeaders(HttpHeaders.CACHE_CONTROL))
        .containsExactly("private, max-age=300");
    assertThat(resposta.getHeaders(HttpHeaders.VARY))
        .anySatisfy(vary -> assertThat(vary).contains("Cookie"));
  }

  @Test
  void varianteDesconhecida404() throws Exception {
    ContaDeTeste titular = contas.criarAtiva();
    FotoId foto = fotosDeTeste.enviarAprovada(titular.id());
    FotoId inexistente = new FotoId(UUID.randomUUID());

    MockHttpServletResponse original =
        resposta(pedir(titular, "/api/fotos/" + foto.valor() + "/original"));
    MockHttpServletResponse deInexistente =
        resposta(pedir(titular, UrlDaFoto.de(inexistente, Variante.NITIDA)));

    assertThat(original.getStatus()).isEqualTo(404);
    assertThat(semInstance(original)).isEqualTo(semInstance(deInexistente));
  }

  @Test
  void idMalformado404() throws Exception {
    ContaDeTeste titular = contas.criarAtiva();
    FotoId inexistente = new FotoId(UUID.randomUUID());

    MockHttpServletResponse malformado = resposta(pedir(titular, "/api/fotos/nao-e-uuid/borrada"));
    MockHttpServletResponse deInexistente =
        resposta(pedir(titular, UrlDaFoto.de(inexistente, Variante.BORRADA)));

    assertThat(malformado.getStatus()).isEqualTo(404);
    assertThat(semInstance(malformado)).isEqualTo(semInstance(deInexistente));
  }

  @Test
  void semSessao401() throws Exception {
    ContaDeTeste titular = contas.criarAtiva();
    FotoId foto = fotosDeTeste.enviarAprovada(titular.id());

    mvc.perform(get(UrlDaFoto.de(foto, Variante.BORRADA)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
  }

  private ResultActions pedir(ContaDeTeste conta, String url) throws Exception {
    return mvc.perform(get(url).cookie(cookieDe(conta)));
  }

  private static MockHttpServletResponse resposta(ResultActions acoes) {
    return acoes.andReturn().getResponse();
  }

  /** O corpo com o valor de {@code instance} esvaziado; o resto, byte a byte. */
  private static String semInstance(MockHttpServletResponse resposta) throws Exception {
    return resposta
        .getContentAsString(StandardCharsets.UTF_8)
        .replaceFirst("\"instance\":\"[^\"]*\"", "\"instance\":\"\"");
  }

  private static Matcher<String> semOId(FotoId foto) {
    return not(containsString(foto.valor().toString()));
  }

  private static Cookie cookieDe(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
