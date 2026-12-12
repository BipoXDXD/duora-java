package bipotheking.net.duora.conta;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.dominio.Email;
import bipotheking.net.duora.conta.dominio.Token;
import bipotheking.net.duora.moderacao.MotivoDenuncia;
import bipotheking.net.duora.moderacao.TextosDeMotivo;
import bipotheking.net.duora.moderacao.dominio.MotivoBanimento;
import bipotheking.net.duora.nucleo.Idioma;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ContaIndisponivelApiTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1991, 8, 20);

  @Autowired private ContasDeTeste contas;
  @Autowired private PedidoDeEntrada pedidoDeEntrada;
  @Autowired private PlatformTransactionManager transacoes;
  @Autowired private RandomGenerator aleatorio;

  @Test
  void contaAtivaNaoRecebeSituacao() throws Exception {
    ContaDeTeste ativa = contas.criarAtiva();

    mvc.perform(get("/api/conta").cookie(cookieDe(ativa)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.estado").value("ATIVA"))
        .andExpect(jsonPath("$.situacao").doesNotExist())
        .andExpect(jsonPath("$.motivo").doesNotExist());
  }

  @Test
  void contaExcluidaRecebe403SemSituacao() throws Exception {
    ContaDeTeste excluida = contas.criar(EstadoConta.EXCLUIDA, null);

    mvc.perform(get("/api/conta").cookie(cookieDe(excluida)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"))
        .andExpect(jsonPath("$.situacao").doesNotExist())
        .andExpect(jsonPath("$.motivo").doesNotExist());
  }

  @Test
  void contaSuspensaSemDenunciaRecebeFallbackNeutro() throws Exception {
    ContaDeTeste suspensa = contas.criar(EstadoConta.SUSPENSA, NASCIMENTO);

    mvc.perform(get("/api/conta").cookie(cookieDe(suspensa)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"))
        .andExpect(jsonPath("$.situacao").value("SUSPENSA"))
        .andExpect(
            jsonPath("$.motivo")
                .value("Sua conta está suspensa enquanto analisamos uma denúncia."));

    mvc.perform(get("/api/teste/so-ativa").cookie(cookieDe(suspensa)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"))
        .andExpect(jsonPath("$.situacao").value("SUSPENSA"))
        .andExpect(
            jsonPath("$.motivo")
                .value("Sua conta está suspensa enquanto analisamos uma denúncia."));
  }

  @Test
  void contaSuspensaPorPareceMenorRecebeMotivoEspecifico() throws Exception {
    ContaDeTeste denunciante = contas.criarAtiva();
    ContaDeTeste suspensa = contas.criar(EstadoConta.SUSPENSA, NASCIMENTO);
    inserirDenuncia(denunciante.id(), suspensa.id(), MotivoDenuncia.PARECE_MENOR, "PENDENTE");

    mvc.perform(get("/api/conta").cookie(cookieDe(suspensa)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"))
        .andExpect(jsonPath("$.situacao").value("SUSPENSA"))
        .andExpect(jsonPath("$.motivo").value(TextosDeMotivo.para(MotivoDenuncia.PARECE_MENOR)));
  }

  @Test
  void contaBanidaPorFotoSensivelRecebeMotivoDeFotoEmGetEConfirmar() throws Exception {
    ContaDeTeste admin = contas.criarAtiva();
    ContaDeTeste banida = contas.criar(EstadoConta.BANIDA, NASCIMENTO);
    inserirBanimento(banida.id(), MotivoBanimento.FOTO_SENSIVEL, null, admin.id());

    mvc.perform(get("/api/conta").cookie(cookieDe(banida)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"))
        .andExpect(jsonPath("$.situacao").value("BANIDA"))
        .andExpect(jsonPath("$.motivo").value("Foto de perfil com conteúdo proibido."));

    String token = pedirLink(emailDe(banida));
    mvc.perform(
            post("/api/conta/confirmar")
                .header(MesmaOrigem.CABECALHO, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}")
                .with(OrigemDeTeste.ipAleatorio()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"))
        .andExpect(jsonPath("$.situacao").value("BANIDA"))
        .andExpect(jsonPath("$.motivo").value("Foto de perfil com conteúdo proibido."));
  }

  @ParameterizedTest
  @EnumSource(MotivoDenuncia.class)
  void contaBanidaPorDenunciaConfirmadaRecebeTextoCorrespondente(MotivoDenuncia motivo)
      throws Exception {
    ContaDeTeste admin = contas.criarAtiva();
    ContaDeTeste denunciante = contas.criarAtiva();
    ContaDeTeste banida = contas.criar(EstadoConta.BANIDA, NASCIMENTO);
    UUID denunciaId = inserirDenuncia(denunciante.id(), banida.id(), motivo, "CONFIRMADA");
    inserirBanimento(banida.id(), MotivoBanimento.DENUNCIA_CONFIRMADA, denunciaId, admin.id());

    mvc.perform(get("/api/teste/so-ativa").cookie(cookieDe(banida)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"))
        .andExpect(jsonPath("$.situacao").value("BANIDA"))
        .andExpect(jsonPath("$.motivo").value(TextosDeMotivo.para(motivo)));
  }

  @Test
  void contaBanidaSemRegistroDeBanimentoRecebeFallback() throws Exception {
    ContaDeTeste banida = contas.criar(EstadoConta.BANIDA, NASCIMENTO);

    mvc.perform(get("/api/conta").cookie(cookieDe(banida)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.codigo").value("CONTA_INDISPONIVEL"))
        .andExpect(jsonPath("$.situacao").value("BANIDA"))
        .andExpect(jsonPath("$.motivo").value("Violação dos termos de uso."));
  }

  private UUID inserirDenuncia(
      ContaId denunciante, ContaId denunciado, MotivoDenuncia motivo, String situacao) {
    UUID id = UUID.randomUUID();
    OffsetDateTime agora = OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC);
    jdbc.sql(
            """
            insert into denuncia (
                id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
                situacao, criada_em, resolvida_em
            )
            values (:id, 'PESSOA', :denunciante, :denunciado, :motivo, 'ENCONTRO', :ref,
                :situacao, :agora, :resolvidaEm)
            """)
        .param("id", id)
        .param("denunciante", denunciante.valor())
        .param("denunciado", denunciado.valor())
        .param("motivo", motivo.name())
        .param("ref", UUID.randomUUID().toString())
        .param("situacao", situacao)
        .param("agora", agora)
        .param("resolvidaEm", "PENDENTE".equals(situacao) ? null : agora)
        .update();
    return id;
  }

  private void inserirBanimento(
      ContaId alvo, MotivoBanimento motivo, UUID denunciaId, ContaId admin) {
    jdbc.sql(
            """
            insert into banimento (conta_id, motivo, denuncia_id, admin, banida_em)
            values (:conta, :motivo, :denuncia, :admin, :agora)
            """)
        .param("conta", alvo.valor())
        .param("motivo", motivo.name())
        .param("denuncia", denunciaId)
        .param("admin", admin.valor())
        .param("agora", OffsetDateTime.ofInstant(INICIO, ZoneOffset.UTC))
        .update();
  }

  private String pedirLink(String email) {
    Token token = Token.novo(aleatorio);
    new TransactionTemplate(transacoes)
        .executeWithoutResult(
            _ -> pedidoDeEntrada.registrarNaTransacao(Email.de(email), token, Idioma.PT));
    return token.valor();
  }

  private static String emailDe(ContaDeTeste conta) {
    return conta.id().valor() + "@teste.duora.invalid";
  }

  private static Cookie cookieDe(ContaDeTeste conta) {
    String[] partes = conta.cookie().split("=", 2);
    return new Cookie(partes[0], partes[1]);
  }
}
