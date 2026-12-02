package bipotheking.net.duora.encontro.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.encontro.RepositorioDeSalas;
import bipotheking.net.duora.game.Assento;
import bipotheking.net.duora.game.Estado;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

/** Uma carga corrompida jamais vira um jogo parcial nem revela sua representação persistida. */
@ExtendWith(OutputCaptureExtension.class)
class CodecDaSalaTest extends BancoDeTeste {

  private static final String APELIDO = "NomeReservadoDoCodec";
  @Autowired private ContasDeTeste contas;
  @Autowired private RepositorioDeSalas repositorio;
  @Autowired private TransactionTemplate transacao;

  private record SalaPreparada(Cookie assento, String convite) {
    @Override
    public String toString() {
      return "SalaPreparada[***]";
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "versao",
        "cenario",
        "peca",
        "lugar",
        "projecao",
        "apelido-longo",
        "apelido-espacos",
        "apelido-controle",
        "anonima-sem-convite",
        "privada-b-sem-reserva"
      })
  void snapshotDesconhecidoOuInconsistenteFalhaSemCarga(String defeito, CapturedOutput logs)
      throws Exception {
    SalaPreparada preparada =
        "privada-b-sem-reserva".equals(defeito) ? criarPrivadaCompleta() : null;
    Cookie assento = preparada == null ? criar() : preparada.assento();
    switch (defeito) {
      case "versao" -> jdbc.sql("update sala_compartilhada set versao_snapshot = 99").update();
      case "cenario" ->
          jdbc.sql("update sala_compartilhada set cenario_id = 'desconhecido'").update();
      case "peca" ->
          jdbc.sql(
                  """
                  update sala_compartilhada set snapshot = jsonb_set(snapshot,
                      '{estado,composicao}', '{"peca-inexistente":"C1"}'::jsonb)
                  """)
              .update();
      case "lugar" ->
          jdbc.sql(
                  """
                  update sala_compartilhada set snapshot = jsonb_set(snapshot,
                      '{estado,composicao}', '{"telescopio":"lugar-inexistente"}'::jsonb)
                  """)
              .update();
      case "projecao" ->
          jdbc.sql(
                  """
                  update sala_compartilhada set snapshot = jsonb_set(snapshot,
                      '{participantes,A,resumoToken}', to_jsonb(repeat('f', 64)))
                  """)
              .update();
      case "apelido-longo", "apelido-espacos", "apelido-controle" -> {
        String apelido =
            switch (defeito) {
              case "apelido-longo" -> "abcdefghijklmnopqrstu";
              case "apelido-espacos" -> " " + APELIDO + " ";
              default -> "Nome\tPrivado";
            };
        jdbc.sql(
                "update sala_compartilhada set snapshot = jsonb_set(snapshot,"
                    + " '{participantes,A,apelido}', to_jsonb(cast(:apelido as text)))")
            .param("apelido", apelido)
            .update();
      }
      case "anonima-sem-convite" -> {
        jdbc.sql("delete from sala_convite").update();
        jdbc.sql("update sala_compartilhada set convite_valor = null").update();
      }
      case "privada-b-sem-reserva" -> {
        jdbc.sql(
                "update sala_compartilhada set convite_valor = :convite, ocupa_vaga_desde = null,"
                    + " snapshot = jsonb_set(snapshot, '{reservado}', 'null'::jsonb)")
            .param("convite", preparada.convite())
            .update();
        jdbc.sql(
                "insert into sala_convite (tipo, convite_resumo, sala_id) select tipo,"
                    + " resumo_convite, id from sala_compartilhada")
            .update();
      }
      default -> throw new AssertionError(defeito);
    }
    String anterior = impressaoDoAggregate();

    mvc.perform(get("/api/sala").cookie(assento))
        .andExpect(status().isInternalServerError())
        .andExpect(content().string(not(containsString(APELIDO))))
        .andExpect(content().string(not(containsString("composicao"))));
    assertThat(logs.getAll()).doesNotContain(APELIDO, "peca-inexistente", "lugar-inexistente");
    assertThat(logs.getAll()).doesNotContain("abcdefghijklmnopqrstu", "Nome\tPrivado");
    assertThat(impressaoDoAggregate()).isEqualTo(anterior);
    assertThat(
            jdbc.sql("select versao_snapshot from sala_compartilhada")
                .query(Integer.class)
                .single())
        .isEqualTo("versao".equals(defeito) ? 99 : 1);
  }

  private String impressaoDoAggregate() {
    return jdbc.sql(
            """
            select md5(jsonb_build_object('sala', to_jsonb(s),
              'assentos', (select jsonb_agg(to_jsonb(a) order by a.assento) from sala_assento a where a.sala_id = s.id),
              'contas', (select jsonb_agg(to_jsonb(a) order by a.assento) from sala_conta_ativa a where a.sala_id = s.id),
              'convite', (select to_jsonb(c) from sala_convite c where c.sala_id = s.id))::text)
            from sala_compartilhada s
            """)
        .query(String.class)
        .single();
  }

  private SalaPreparada criarPrivadaCompleta() throws Exception {
    var ana = contas.criar(APELIDO, LocalDate.of(1990, 1, 1));
    var bruno = contas.criar("Bruno", LocalDate.of(1990, 1, 1));
    String tokenA = "token-legado-codec-a";
    String tokenB = "token-legado-codec-b";
    String convite = "convite-legado-codec";
    String resumoA = sha256(tokenA);
    String resumoB = sha256(tokenB);
    String resumoConvite = sha256(convite);
    Instant agora = repositorio.agora();
    transacao.executeWithoutResult(_ ->
        repositorio.gravar(
            new RepositorioDeSalas.Registro(
                "abcdef0123456789",
                "PRIVADA",
                "terraco",
                agora,
                agora,
                agora,
                resumoConvite,
                null,
                null,
                null,
                new RepositorioDeSalas.Conteudo(
                    Estado.inicial(),
                    Map.of(
                        Assento.A,
                        new RepositorioDeSalas.Pessoa(
                            Assento.A, APELIDO, resumoA, ana.id().valor())),
                    new RepositorioDeSalas.Pessoa(Assento.B, "Bruno", resumoB, bruno.id().valor()),
                    Set.of(Assento.A),
                    Map.of(Assento.A, agora)),
                Map.of(Assento.A, resumoA))));
    return new SalaPreparada(new Cookie("duora_assento", tokenA), convite);
  }

  private static String sha256(String valor) throws Exception {
    byte[] resumo =
        MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8));
    return HexFormat.of().formatHex(resumo);
  }

  @Test
  void encerramentoRedigeSnapshotSemInventarParticipantes() throws Exception {
    Cookie assento = criar();
    mvc.perform(post("/api/sala/sair").cookie(assento).header(MesmaOrigem.CABECALHO, "1"))
        .andExpect(status().isNoContent());

    assertThat(
            jdbc.sql(
                    """
                    select count(*) from sala_compartilhada
                    where snapshot is null and convite_valor is null and encerrada_em is not null
                    """)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    assertThat(jdbc.sql("select count(*) from sala_convite").query(Integer.class).single())
        .isZero();
    assertThat(jdbc.sql("select count(*) from sala_conta_ativa").query(Integer.class).single())
        .isZero();
    mvc.perform(get("/api/sala").cookie(assento)).andExpect(status().isGone());
  }

  private Cookie criar() throws Exception {
    String cookie =
        mvc.perform(
                post("/api/salas")
                    .header(MesmaOrigem.CABECALHO, "1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"apelido\":\"" + APELIDO + "\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getHeader("Set-Cookie");
    assertThat(cookie).isNotNull();
    String token = cookie.split(";", 2)[0].split("=", 2)[1];
    assertThat(cookie.toLowerCase(Locale.ROOT)).contains("httponly");
    return new Cookie("duora_assento", token);
  }
}
