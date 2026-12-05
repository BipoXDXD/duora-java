package bipotheking.net.duora.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * HTTP real entre processos: nenhuma autorização ou persistência depende de memória compartilhada.
 */
class ConexoesEntreInstanciasTest {
  private static JvmsDeConexao jvms;

  @BeforeAll
  static void iniciar() throws Exception {
    jvms = new JvmsDeConexao();
  }

  @AfterAll
  static void fechar() throws Exception {
    if (jvms != null) jvms.close();
  }

  @Test
  void duasJvmsReaisCompartilhamSessaoESchemaAposReinicio() throws Exception {
    var cenario = jvms.cenario(6);
    assertThat(jvms.a().pid()).isNotEqualTo(ProcessHandle.current().pid());
    assertThat(jvms.b().pid())
        .isNotEqualTo(ProcessHandle.current().pid())
        .isNotEqualTo(jvms.a().pid());
    assertThat(jvms.a().porta()).isNotEqualTo(jvms.b().porta());
    assertThat(jvms.a().esquema()).isEqualTo(jvms.b().esquema());
    assertThat(jvms.a().versaoDoPostgres()).isBetween(180000, 189999);
    assertThat(jvms.b().versaoDoPostgres()).isBetween(180000, 189999);
    assertThat(jvms.a().pedir("GET", "/api/conta", cenario.ana().cookie(), null).codigo())
        .isEqualTo(200);
    assertThat(jvms.b().pedir("GET", "/api/conta", cenario.ana().cookie(), null).codigo())
        .isEqualTo(200);
    long pidAnterior = jvms.a().pid();
    jvms.reiniciarA();
    assertThat(ProcessHandle.of(pidAnterior).map(ProcessHandle::isAlive).orElse(false)).isFalse();
    assertThat(jvms.a().pid()).isNotEqualTo(pidAnterior).isNotEqualTo(jvms.b().pid());
    assertThat(jvms.a().porta()).isNotEqualTo(jvms.b().porta());
    assertThat(jvms.a().esquema()).isEqualTo(jvms.b().esquema());
    assertThat(jvms.a().pedir("GET", "/api/conta", cenario.ana().cookie(), null).codigo())
        .isEqualTo(200);
    assertThat(jvms.b().pedir("POST", "/api/conta/sair", cenario.ana().cookie(), null).codigo())
        .isEqualTo(204);
    assertThat(jvms.a().pedir("GET", "/api/conta", cenario.ana().cookie(), null).codigo())
        .isEqualTo(204);
  }

  @Test
  void envioEmUmaJvmPodeSerResolvidoNaOutraSemDuplicarNoRetry() throws Exception {
    var cenario = jvms.cenario(0);
    assertThat(jvms.a().pid()).isNotEqualTo(ProcessHandle.current().pid());
    assertThat(jvms.b().pid())
        .isNotEqualTo(jvms.a().pid())
        .isNotEqualTo(ProcessHandle.current().pid());
    assertThat(jvms.a().porta()).isNotEqualTo(jvms.b().porta());
    assertThat(jvms.a().esquema()).isEqualTo(jvms.b().esquema());
    assertThat(jvms.a().versaoDoPostgres()).isBetween(180000, 189999);
    assertThat(jvms.b().versaoDoPostgres()).isBetween(180000, 189999);

    String caminho = "/api/conexoes/" + cenario.conexao() + "/mensagens";
    try (var sse = new SseDaConexao(jvms.b().uri("/api/eventos"), cenario.bia().cookie())) {
      var enviada =
          jvms.a()
              .pedir(
                  "POST",
                  caminho,
                  cenario.ana().cookie(),
                  Map.of("texto", "Olá do nó A"),
                  Map.of("Idempotency-Key", "n6-envio-1"));
      assertThat(enviada.codigo()).isEqualTo(201);
      JsonNode evento = sse.evento("chat.conexao.mensagem");
      assertThat(evento.propertyNames())
          .containsExactlyInAnyOrder("conexaoId", "mensagemId", "seq");
      assertThat(evento.get("conexaoId").asString()).isEqualTo(cenario.conexao().toString());
      assertThat(evento.get("mensagemId").asString())
          .isEqualTo(enviada.json().get("id").asString());
      String id = enviada.json().get("id").asString();
      assertThat(enviada.json().propertyNames())
          .containsExactlyInAnyOrder(
              "id", "seq", "minha", "tipo", "segmentos", "encontroId", "criadaEm");
      assertThat(enviada.json().get("minha").asBoolean()).isTrue();
      var recebida = jvms.b().pedir("GET", caminho + "/" + id, cenario.bia().cookie(), null);
      assertThat(recebida.codigo()).isEqualTo(200);
      assertThat(recebida.json().get("id").asString()).isEqualTo(id);
      assertThat(recebida.json().get("minha").asBoolean()).isFalse();
      assertThat(
              jvms.b().pedir("GET", caminho + "/" + id, cenario.terceira().cookie(), null).codigo())
          .isEqualTo(404);
      assertThat(recebida.json().get("segmentos").toString()).contains("Olá do nó A");
      var repetida =
          jvms.b()
              .pedir(
                  "POST",
                  caminho,
                  cenario.ana().cookie(),
                  Map.of("texto", "Olá do nó A"),
                  Map.of("Idempotency-Key", "n6-envio-1"));
      assertThat(repetida.codigo()).isEqualTo(201);
      assertThat(repetida.json().get("id").asString()).isEqualTo(id);
      assertThat(jvms.quantidadeDeMensagens(cenario.conexao())).isEqualTo(1);
    }
  }

  @Test
  void rollbackDeCommitNaoPublicaNemConcluiChaveERetryNoOutroNoPersisteUmaVez() throws Exception {
    var cenario = jvms.cenario(1);
    String caminho = mensagens(cenario.conexao());
    jvms.jdbc()
        .sql(
            """
            create function n6_falhar_commit() returns trigger language plpgsql as $$
            begin raise exception 'falha de commit controlada da fixture'; end $$
            """)
        .update();
    try {
      jvms.jdbc()
          .sql(
              "create constraint trigger n6_falha_de_commit after insert on mensagem_conexao "
                  + "deferrable initially deferred for each row when (new.conexao_id = '"
                  + cenario.conexao()
                  + "'::uuid) execute function n6_falhar_commit()")
          .update();
      try {
        var falha =
            jvms.a()
                .pedir(
                    "POST",
                    caminho,
                    cenario.ana().cookie(),
                    Map.of("texto", "Tentativa que reverte"),
                    Map.of("Idempotency-Key", "n6-rollback-0001"));
        assertThat(falha.codigo()).isEqualTo(500);
        assertThat(jvms.quantidadeDeMensagens(cenario.conexao())).isZero();
        assertThat(eventosDaConexao(cenario.conexao())).isZero();
        assertThat(
                jvms.jdbc()
                    .sql(
                        "select count(*) from chave_de_idempotencia where chave = :chave and resposta is not null")
                    .param("chave", "n6-rollback-0001")
                    .query(Integer.class)
                    .single())
            .isZero();
      } finally {
        jvms.jdbc().sql("drop trigger n6_falha_de_commit on mensagem_conexao").update();
      }
      var retry =
          jvms.b()
              .pedir(
                  "POST",
                  caminho,
                  cenario.ana().cookie(),
                  Map.of("texto", "Tentativa que reverte"),
                  Map.of("Idempotency-Key", "n6-rollback-0001"));
      assertThat(retry.codigo()).isEqualTo(201);
      assertThat(jvms.quantidadeDeMensagens(cenario.conexao())).isEqualTo(1);
      assertThat(eventosDaConexao(cenario.conexao())).isEqualTo(2);
      assertThat(
              jvms.a()
                  .pedir(
                      "GET",
                      caminho + "/" + retry.json().get("id").asString(),
                      cenario.bia().cookie(),
                      null)
                  .codigo())
          .isEqualTo(200);
    } finally {
      jvms.jdbc().sql("drop function n6_falhar_commit()").update();
    }
  }

  @Test
  void desfazerNoOutroNoRevogaConteudoERetryConfirmado() throws Exception {
    var cenario = jvms.cenario(2);
    String caminho = mensagens(cenario.conexao());
    var enviada =
        jvms.a()
            .pedir(
                "POST",
                caminho,
                cenario.ana().cookie(),
                Map.of("texto", "Conversa privada"),
                Map.of("Idempotency-Key", "n6-revogacao-0001"));
    assertThat(enviada.codigo()).isEqualTo(201);
    assertThat(
            jvms.b()
                .pedir("DELETE", "/api/conexoes/" + cenario.conexao(), cenario.bia().cookie(), null)
                .codigo())
        .isEqualTo(204);
    assertThat(
            jvms.a()
                .pedir(
                    "GET",
                    caminho + "/" + enviada.json().get("id").asString(),
                    cenario.ana().cookie(),
                    null)
                .codigo())
        .isEqualTo(404);
    assertThat(
            jvms.a()
                .pedir(
                    "POST",
                    caminho,
                    cenario.ana().cookie(),
                    Map.of("texto", "Conversa privada"),
                    Map.of("Idempotency-Key", "n6-revogacao-0001"))
                .codigo())
        .isEqualTo(404);
    assertThat(
            jvms.b()
                .pedir("DELETE", "/api/conexoes/" + cenario.conexao(), cenario.ana().cookie(), null)
                .codigo())
        .isEqualTo(204);
    assertThat(jvms.quantidadeDeMensagens(cenario.conexao())).isEqualTo(1);
  }

  @Test
  void cotaPostgresImpedeDecimoPrimeiroEnvioDivididoEntreDuasJvms() throws Exception {
    var cenario = jvms.cenario(7);
    assertThat(jvms.a().pid()).isNotEqualTo(jvms.b().pid());
    for (int i = 0; i < 10; i++) {
      NoDaConexao no = i % 2 == 0 ? jvms.a() : jvms.b();
      UUID conexao = i % 2 == 0 ? cenario.conexao() : cenario.outraConexao();
      var enviada =
          no.pedir(
              "POST",
              mensagens(conexao),
              cenario.ana().cookie(),
              Map.of("texto", "Mensagem " + i),
              Map.of("Idempotency-Key", "n6-cota-entre-jvms-000" + i));
      assertThat(enviada.codigo()).as("admissão " + (i + 1)).isEqualTo(201);
    }
    assertThat(jvms.quantidadeDeMensagens(cenario.conexao())).isEqualTo(5);
    assertThat(jvms.quantidadeDeMensagens(cenario.outraConexao())).isEqualTo(5);

    // Cada bucket local consumiu somente cinco admissões. Recolocar as dez no instante PG
    // torna a próxima recusa dependente da cota compartilhada, sem esperar/refazer buckets.
    assertThat(
            jvms.jdbc()
                .sql(
                    "update mensagem_conexao set admitida_em = clock_timestamp() where autor = :autor")
                .param("autor", cenario.ana().id().valor())
                .update())
        .isEqualTo(10);
    var recusada =
        jvms.a()
            .pedir(
                "POST",
                mensagens(cenario.outraConexao()),
                cenario.ana().cookie(),
                Map.of("texto", "Décima primeira mensagem"),
                Map.of("Idempotency-Key", "n6-cota-entre-jvms-0010"));
    assertThat(recusada.codigo()).isEqualTo(429);
    assertThat(recusada.json().get("codigo").asString()).isEqualTo("LIMITE_DE_TAXA");
    assertThat(recusada.cabecalho("Retry-After")).isEqualTo("10");
    assertThat(jvms.quantidadeDeMensagens(cenario.conexao())).isEqualTo(5);
    assertThat(jvms.quantidadeDeMensagens(cenario.outraConexao())).isEqualTo(5);
    assertThat(eventosDaConexao(cenario.conexao())).isEqualTo(10);
    assertThat(eventosDaConexao(cenario.outraConexao())).isEqualTo(10);
    assertThat(
            jvms.jdbc()
                .sql(
                    "select count(*) from chave_de_idempotencia where chave = :chave and resposta is not null")
                .param("chave", "n6-cota-entre-jvms-0010")
                .query(Integer.class)
                .single())
        .isZero();
  }

  @Test
  void bloqueioContextualNoOutroNoRevogaHistoricoEPerfilSemRevelarMotivo() throws Exception {
    var cenario = jvms.cenario(3);
    JsonNode enviada = enviar(jvms.a(), cenario, true, "Texto anterior ao bloqueio");
    assertThat(
            jvms.b()
                .pedir(
                    "POST",
                    "/api/bloqueios",
                    cenario.bia().cookie(),
                    Map.of(
                        "contexto", Map.of("tipo", "CONEXAO", "id", cenario.conexao().toString())))
                .codigo())
        .isEqualTo(204);
    var negada =
        jvms.a()
            .pedir(
                "GET",
                mensagens(cenario.conexao()) + "/" + enviada.get("id").asString(),
                cenario.ana().cookie(),
                null);
    assertThat(negada.codigo()).isEqualTo(404);
    assertThat(negada.json().get("codigo").asString()).isEqualTo("CONEXAO_INEXISTENTE");
    assertThat(
            jvms.a()
                .pedir(
                    "GET",
                    "/api/conexoes/" + cenario.conexao() + "/perfil",
                    cenario.ana().cookie(),
                    null)
                .codigo())
        .isEqualTo(404);
    assertThat(
            jvms.a()
                .pedir(
                    "POST",
                    mensagens(cenario.conexao()),
                    cenario.ana().cookie(),
                    Map.of("texto", "Envio após bloqueio"))
                .codigo())
        .isEqualTo(404);
  }

  @Test
  void exclusaoNoOutroNoApagaApenasMensagensDoAutorEImpedeEscritorTardio() throws Exception {
    var cenario = jvms.cenario(4);
    JsonNode enviada = enviar(jvms.a(), cenario, true, "Mensagem de Ana");
    enviar(jvms.b(), cenario, false, "Mensagem de Bia");
    assertThat(
            jvms.b()
                .pedir(
                    "POST", "/api/conta/exclusao", cenario.ana().cookie(), Map.of("confirmo", true))
                .codigo())
        .isEqualTo(204);
    assertThat(
            jvms.a()
                .pedir(
                    "GET",
                    mensagens(cenario.conexao()) + "/" + enviada.get("id").asString(),
                    cenario.bia().cookie(),
                    null)
                .codigo())
        .isEqualTo(404);
    assertThat(
            jvms.a()
                .pedir(
                    "POST",
                    mensagens(cenario.conexao()),
                    cenario.bia().cookie(),
                    Map.of("texto", "Envio após exclusão"))
                .codigo())
        .isEqualTo(404);
    assertThat(
            jvms.jdbc()
                .sql("select count(*) from mensagem_conexao where autor = :autor")
                .param("autor", cenario.ana().id().valor())
                .query(Integer.class)
                .single())
        .isZero();
    assertThat(
            jvms.jdbc()
                .sql(
                    "select count(*) from mensagem_conexao where conexao_id = :conexao and autor = :autor")
                .param("conexao", cenario.conexao())
                .param("autor", cenario.bia().id().valor())
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void marcoDoReceptorPersisteAoReiniciarUmaJvmSemAvisarOAutor() throws Exception {
    var cenario = jvms.cenario(5);
    JsonNode primeira = enviar(jvms.a(), cenario, true, "Mensagem para leitura");
    assertThat(resumo(jvms.b(), cenario, false).get("naoLidas").asInt()).isEqualTo(1);
    assertThat(resumo(jvms.a(), cenario, true).get("naoLidas").asInt()).isZero();
    long anterior =
        jvms.jdbc()
            .sql("select coalesce(max(seq), 0) from evento_conta")
            .query(Long.class)
            .single();
    long ate = primeira.get("seq").asLong();
    assertThat(
            jvms.b()
                .pedir(
                    "POST",
                    "/api/conexoes/" + cenario.conexao() + "/lidas",
                    cenario.bia().cookie(),
                    Map.of("ate", ate))
                .codigo())
        .isEqualTo(204);
    assertThat(
            jvms.jdbc()
                .sql(
                    "select count(*) from evento_conta where seq > :seq and conta_id = :conta and nome = 'chat.conexao.lida'")
                .param("seq", anterior)
                .param("conta", cenario.ana().id().valor())
                .query(Integer.class)
                .single())
        .isZero();
    assertThat(
            jvms.jdbc()
                .sql(
                    "select count(*) from evento_conta where seq > :seq and conta_id = :conta and nome = 'chat.conexao.lida'")
                .param("seq", anterior)
                .param("conta", cenario.bia().id().valor())
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    assertThat(
            jvms.jdbc()
                .sql(
                    "select ultima_lida_seq from leitura_conexao where conexao_id = :conexao and conta_id = :conta")
                .param("conexao", cenario.conexao())
                .param("conta", cenario.bia().id().valor())
                .query(Long.class)
                .single())
        .isEqualTo(ate);
    JsonNode eventoDeLeitura =
        tools.jackson.databind.json.JsonMapper.builder()
            .build()
            .readTree(
                jvms.jdbc()
                    .sql(
                        "select dados::text from evento_conta where seq > :seq and nome = 'chat.conexao.lida' and conta_id = :conta")
                    .param("seq", anterior)
                    .param("conta", cenario.bia().id().valor())
                    .query(String.class)
                    .single());
    assertThat(eventoDeLeitura.propertyNames()).containsExactlyInAnyOrder("conexaoId", "ate");
    assertThat(eventoDeLeitura.get("ate").asLong()).isEqualTo(ate);
    assertThat(eventoDeLeitura.get("conexaoId").asString()).isEqualTo(cenario.conexao().toString());
    long pidAnterior = jvms.a().pid();
    jvms.reiniciarA();
    assertThat(jvms.a().pid()).isNotEqualTo(pidAnterior).isNotEqualTo(jvms.b().pid());
    assertThat(resumo(jvms.a(), cenario, false).get("naoLidas").asInt()).isZero();
    assertThat(
            jvms.a()
                .pedir(
                    "GET",
                    mensagens(cenario.conexao()) + "/" + primeira.get("id").asString(),
                    cenario.bia().cookie(),
                    null)
                .codigo())
        .isEqualTo(200);
    assertThat(
            jvms.jdbc()
                .sql(
                    "select ultima_lida_seq from leitura_conexao where conexao_id = :conexao and conta_id = :conta")
                .param("conexao", cenario.conexao())
                .param("conta", cenario.bia().id().valor())
                .query(Long.class)
                .single())
        .isEqualTo(ate);
    assertThat(jvms.quantidadeDeMensagens(cenario.conexao())).isEqualTo(1);
  }

  private static String mensagens(UUID conexao) {
    return "/api/conexoes/" + conexao + "/mensagens";
  }

  private static JsonNode enviar(
      NoDaConexao no, ConexoesDeTeste.Cenario cenario, boolean ana, String texto) throws Exception {
    var enviada =
        no.pedir(
            "POST",
            mensagens(cenario.conexao()),
            (ana ? cenario.ana() : cenario.bia()).cookie(),
            Map.of("texto", texto));
    assertThat(enviada.codigo()).isEqualTo(201);
    return enviada.json();
  }

  private static int eventosDaConexao(UUID conexao) {
    return jvms.jdbc()
        .sql(
            "select count(*) from evento_conta where nome = 'chat.conexao.mensagem' and dados ->> 'conexaoId' = :conexao")
        .param("conexao", conexao.toString())
        .query(Integer.class)
        .single();
  }

  private static JsonNode resumo(NoDaConexao no, ConexoesDeTeste.Cenario cenario, boolean ana)
      throws Exception {
    var resposta =
        no.pedir("GET", "/api/conexoes", (ana ? cenario.ana() : cenario.bia()).cookie(), null);
    assertThat(resposta.codigo()).isEqualTo(200);
    assertThat(resposta.json().isArray()).isTrue();
    for (JsonNode item : resposta.json()) {
      if (item.get("id").asString().equals(cenario.conexao().toString())) return item;
    }
    throw new AssertionError("Conexão ativa ausente na lista autorizada");
  }
}
