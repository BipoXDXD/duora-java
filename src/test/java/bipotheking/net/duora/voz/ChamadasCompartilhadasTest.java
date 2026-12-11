package bipotheking.net.duora.voz;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContaId;
import bipotheking.net.duora.voz.dominio.AcaoDaChamada;
import bipotheking.net.duora.voz.dominio.Chamada;
import bipotheking.net.duora.voz.dominio.RegrasDeChamada;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Provas multi-JVM de estado compartilhado, ocupações, fencing e expiração em PostgreSQL 18. */
class ChamadasCompartilhadasTest {

  private static final Instant T0 = Instant.parse("2026-12-05T12:00:00Z");

  private static JvmsDeVoz jvms;
  private static JvmsDeVoz.Contas contas;

  @BeforeAll
  static void iniciar() throws Exception {
    jvms = JvmsDeVoz.iniciarComRelogioPgControlado();
    contas = jvms.contas();
  }

  @AfterAll
  static void fechar() {
    if (jvms != null) {
      jvms.close();
    }
  }

  @BeforeEach
  void preparar() {
    jvms.limparVoz();
    jvms.definirRelogioPg(T0);
  }

  @Test
  void duasJvmsDisputamConta() throws Exception {
    assertThat(jvms.a().pid()).isNotEqualTo(ProcessHandle.current().pid());
    assertThat(jvms.b().pid())
        .isNotEqualTo(ProcessHandle.current().pid())
        .isNotEqualTo(jvms.a().pid());
    assertThat(jvms.a().porta()).isNotEqualTo(jvms.b().porta());
    assertThat(jvms.a().esquema()).isEqualTo(jvms.b().esquema());
    assertThat(jvms.a().versaoDoPostgres()).isBetween(180000, 189999);
    assertThat(jvms.b().versaoDoPostgres()).isBetween(180000, 189999);

    UUID conexaoAB = UUID.randomUUID();
    UUID conexaoAC = UUID.randomUUID();
    UUID sessaoA1 = UUID.randomUUID();
    UUID docA1 = UUID.randomUUID();
    UUID sessaoA2 = UUID.randomUUID();
    UUID docA2 = UUID.randomUUID();

    CountDownLatch largada = new CountDownLatch(1);
    CompletableFuture<JsonNode> tentativaA =
        CompletableFuture.supplyAsync(() -> {
          try {
            largada.await(5, TimeUnit.SECONDS);
            return abrir(
                jvms.a(),
                "CONEXAO",
                conexaoAB.toString(),
                contas.ana(),
                contas.bia(),
                contas.ana(),
                sessaoA1,
                docA1);
          } catch (Exception erro) {
            throw new RuntimeException(erro);
          }
        });
    CompletableFuture<JsonNode> tentativaB =
        CompletableFuture.supplyAsync(() -> {
          try {
            largada.await(5, TimeUnit.SECONDS);
            return abrir(
                jvms.b(),
                "CONEXAO",
                conexaoAC.toString(),
                contas.ana(),
                contas.carol(),
                contas.ana(),
                sessaoA2,
                docA2);
          } catch (Exception erro) {
            throw new RuntimeException(erro);
          }
        });

    largada.countDown();
    JsonNode rA = tentativaA.get(20, TimeUnit.SECONDS);
    JsonNode rB = tentativaB.get(20, TimeUnit.SECONDS);

    long sucessos = List.of(rA, rB).stream().filter(r -> r.has("id")).count();
    long indisponiveis =
        List.of(rA, rB).stream()
            .filter(r -> "VOZ_INDISPONIVEL".equals(r.path("erroCodigo").asString("")))
            .count();
    assertThat(sucessos).isEqualTo(1);
    assertThat(indisponiveis).isEqualTo(1);
    assertThat(contarOcupacoesDaConta(contas.ana())).isEqualTo(1);

    // Rollback não pode deixar chamada, ocupação, cota nem evento.
    jvms.limparVoz();
    long eventosAntes =
        jvms.jdbc().sql("select count(*) from evento_conta").query(Long.class).single();
    JsonNode rollback =
        jvms.a()
            .executar(
                "abrirECotaEAbandonar",
                Map.of(
                    "contextoTipo",
                    "CONEXAO",
                    "contextoId",
                    UUID.randomUUID().toString(),
                    "contaA",
                    contas.ana().valor().toString(),
                    "contaB",
                    contas.bia().valor().toString(),
                    "iniciador",
                    contas.ana().valor().toString(),
                    "sessaoId",
                    UUID.randomUUID().toString(),
                    "clienteId",
                    UUID.randomUUID().toString(),
                    "regra",
                    CotasDeVoz.SINAL));
    assertThat(rollback.get("revertido").asBoolean()).isTrue();
    assertThat(jvms.jdbc().sql("select count(*) from chamada_voz").query(Long.class).single())
        .isZero();
    assertThat(jvms.jdbc().sql("select count(*) from ocupacao_voz").query(Long.class).single())
        .isZero();
    assertThat(jvms.jdbc().sql("select count(*) from voz_consumo_taxa").query(Long.class).single())
        .isZero();
    assertThat(jvms.jdbc().sql("select count(*) from evento_conta").query(Long.class).single())
        .isEqualTo(eventosAntes);
  }

  @Test
  void encontroSemToqueSegundoPostReivindicaSemNovoId() throws Exception {
    String encontroId = "a1b2c3d4e5f60708";
    UUID sessaoAna = UUID.randomUUID();
    UUID docAna = UUID.randomUUID();
    UUID sessaoBia = UUID.randomUUID();
    UUID docBia = UUID.randomUUID();

    JsonNode primeira =
        abrir(
            jvms.a(),
            "ENCONTRO",
            encontroId,
            contas.ana(),
            contas.bia(),
            contas.ana(),
            sessaoAna,
            docAna);
    assertThat(primeira.get("estado").asString()).isEqualTo("ATIVA");
    assertThat(primeira.has("toqueAte")).isFalse();
    String chamadaId = primeira.get("id").asString();
    long versaoInicial = primeira.get("versao").asLong();
    long negInicial = primeira.get("negociacao").asLong();

    // GET (atualDe) para o segundo participante nunca reivindica nem renova.
    JsonNode leituraBia =
        jvms.b().executar("atualDe", Map.of("conta", contas.bia().valor().toString()));
    assertThat(leituraBia.get("presente").asBoolean()).isTrue();
    JsonNode chamadaLida = leituraBia.get("chamada");
    assertThat(chamadaLida.get("id").asString()).isEqualTo(chamadaId);
    assertThat(chamadaLida.get("versao").asLong()).isEqualTo(versaoInicial);
    assertThat(chamadaLida.get("negociacao").asLong()).isEqualTo(negInicial);
    JsonNode ocupacaoBiaAntes = ocupacaoDe(chamadaLida, contas.bia());
    assertThat(ocupacaoBiaAntes.has("sessaoId")).isFalse();

    // Segundo POST do segundo participante reivindica a reserva na mesma chamada.
    jvms.avancarRelogioPg(Duration.ofSeconds(5));
    JsonNode segunda =
        abrir(
            jvms.b(),
            "ENCONTRO",
            encontroId,
            contas.ana(),
            contas.bia(),
            contas.bia(),
            sessaoBia,
            docBia);
    assertThat(segunda.get("id").asString()).isEqualTo(chamadaId);
    assertThat(segunda.get("estado").asString()).isEqualTo("ATIVA");
    assertThat(segunda.get("versao").asLong()).isGreaterThan(versaoInicial);
    assertThat(segunda.get("negociacao").asLong()).isGreaterThan(negInicial);
    JsonNode ocupacaoBiaDepois = ocupacaoDe(segunda, contas.bia());
    assertThat(ocupacaoBiaDepois.get("sessaoId").asString()).isEqualTo(sessaoBia.toString());
    assertThat(ocupacaoBiaDepois.get("clienteId").asString()).isEqualTo(docBia.toString());
    assertThat(Instant.parse(ocupacaoBiaDepois.get("venceEm").asString()))
        .isEqualTo(T0.plusSeconds(35));
    assertThat(jvms.jdbc().sql("select count(*) from chamada_voz").query(Long.class).single())
        .isEqualTo(1);
  }

  @Test
  void ausenciaNoEncontroExpiraReservaSemRessuscitar() throws Exception {
    String encontroId = "0102030405060708";
    UUID sessaoAna = UUID.randomUUID();
    UUID docAna = UUID.randomUUID();

    JsonNode primeira =
        abrir(
            jvms.a(),
            "ENCONTRO",
            encontroId,
            contas.ana(),
            contas.bia(),
            contas.ana(),
            sessaoAna,
            docAna);
    String primeiroId = primeira.get("id").asString();
    long neg = primeira.get("negociacao").asLong();

    // Aos 20s, batimento do iniciador renova apenas o lease dele, jamais a reserva do ausente.
    jvms.avancarRelogioPg(Duration.ofSeconds(20));
    JsonNode batida =
        atualizar(
            jvms.a(), primeiroId, contas.ana(), sessaoAna, docAna, neg, AcaoDaChamada.BATIMENTO);
    assertThat(Instant.parse(ocupacaoDe(batida, contas.ana()).get("venceEm").asString()))
        .isEqualTo(T0.plusSeconds(50));
    assertThat(Instant.parse(ocupacaoDe(batida, contas.bia()).get("venceEm").asString()))
        .isEqualTo(T0.plusSeconds(30));

    // Aos 30s, a reserva do segundo participante expira mesmo com o iniciador tendo batido.
    jvms.avancarRelogioPg(Duration.ofSeconds(10));
    assertThat(
            jvms.b()
                .executar("atualDe", Map.of("conta", contas.ana().valor().toString()))
                .get("presente")
                .asBoolean())
        .isFalse();
    JsonNode batidaExpirada =
        atualizar(
            jvms.a(), primeiroId, contas.ana(), sessaoAna, docAna, neg, AcaoDaChamada.BATIMENTO);
    assertThat(batidaExpirada.get("erroCodigo").asString()).isEqualTo("CHAMADA_INEXISTENTE");

    JsonNode expiracao = jvms.b().executar("expirar", Map.of("limite", 10));
    assertThat(expiracao.get("expiradas").asInt()).isEqualTo(1);
    assertThat(
            jvms.jdbc()
                .sql("select estado from chamada_voz where id = :id")
                .param("id", UUID.fromString(primeiroId))
                .query(String.class)
                .single())
        .isEqualTo("EXPIRADA");
    assertThat(jvms.jdbc().sql("select count(*) from ocupacao_voz").query(Long.class).single())
        .isZero();

    // Retomar o mesmo ID expirado nunca ressuscita.
    JsonNode retomarExpirada =
        retomar(jvms.a(), primeiroId, contas.ana(), sessaoAna, docAna, false);
    assertThat(retomarExpirada.get("erroCodigo").asString()).isEqualTo("CHAMADA_INEXISTENTE");

    // Novo POST autorizado no encontro vigente pode abrir outra chamada com novo ID.
    JsonNode nova =
        abrir(
            jvms.a(),
            "ENCONTRO",
            encontroId,
            contas.ana(),
            contas.bia(),
            contas.ana(),
            sessaoAna,
            docAna);
    assertThat(nova.get("id").asString()).isNotEqualTo(primeiroId);
    assertThat(nova.get("estado").asString()).isEqualTo("ATIVA");
  }

  @Test
  void toqueExpiraNoSegundo45() throws Exception {
    // Prova no domínio puro com Clock fixo.
    Clock relogioFixo = Clock.fixed(T0, ZoneOffset.UTC);
    UUID idPuro = UUID.randomUUID();
    ContextoDeVoz ctxPuro = new ContextoDeVoz(TipoDeContexto.CONEXAO, UUID.randomUUID().toString());
    ParticipantesDaVoz parPuro = ParticipantesDaVoz.de(contas.ana(), contas.bia());
    Chamada chamadaPura =
        new Chamada(
            idPuro,
            ctxPuro,
            parPuro,
            contas.ana(),
            EstadoDaChamada.TOCANDO,
            relogioFixo.instant(),
            Optional.of(relogioFixo.instant().plusSeconds(45)),
            Optional.empty(),
            0L,
            0L,
            Optional.of(
                new Chamada.Ocupacao(
                    parPuro.par().menor(),
                    parPuro.par().menor().equals(contas.ana())
                        ? Optional.of(new ClienteDeVoz(UUID.randomUUID(), UUID.randomUUID()))
                        : Optional.empty(),
                    relogioFixo.instant().plusSeconds(45),
                    false,
                    0L)),
            Optional.of(
                new Chamada.Ocupacao(
                    parPuro.par().maior(),
                    parPuro.par().maior().equals(contas.ana())
                        ? Optional.of(new ClienteDeVoz(UUID.randomUUID(), UUID.randomUUID()))
                        : Optional.empty(),
                    relogioFixo.instant().plusSeconds(45),
                    false,
                    0L)));
    assertThat(RegrasDeChamada.expirada(chamadaPura, T0.plusMillis(44_999))).isFalse();
    assertThat(RegrasDeChamada.expirada(chamadaPura, T0.plusMillis(45_000))).isTrue();

    // Prova entre duas JVMs e PostgreSQL: válida em 44.999s, expirada em 45.000s.
    UUID sessaoAna = UUID.randomUUID();
    UUID docAna = UUID.randomUUID();
    UUID sessaoBia = UUID.randomUUID();
    UUID docBia = UUID.randomUUID();
    JsonNode aberta =
        abrir(
            jvms.a(),
            "CONEXAO",
            UUID.randomUUID().toString(),
            contas.ana(),
            contas.bia(),
            contas.ana(),
            sessaoAna,
            docAna);
    String chamadaId = aberta.get("id").asString();
    long neg = aberta.get("negociacao").asLong();
    assertThat(aberta.get("estado").asString()).isEqualTo("TOCANDO");
    assertThat(Instant.parse(aberta.get("toqueAte").asString())).isEqualTo(T0.plusSeconds(45));

    // Iniciador renova o próprio lease aos 25s para que só o toque de 45s delimite o prazo.
    jvms.avancarRelogioPg(Duration.ofSeconds(25));
    atualizar(jvms.a(), chamadaId, contas.ana(), sessaoAna, docAna, neg, AcaoDaChamada.BATIMENTO);

    // Em 44.999s: ainda válida!
    jvms.avancarRelogioPg(Duration.ofMillis(19_999));
    assertThat(
            jvms.b()
                .executar("atualDe", Map.of("conta", contas.bia().valor().toString()))
                .get("presente")
                .asBoolean())
        .isTrue();

    // Em 45.000s: expirada! Aceite falha e expirar fecha com 0 ocupações.
    jvms.avancarRelogioPg(Duration.ofMillis(1));
    assertThat(
            jvms.b()
                .executar("atualDe", Map.of("conta", contas.bia().valor().toString()))
                .get("presente")
                .asBoolean())
        .isFalse();
    JsonNode aceitarTardio =
        atualizar(jvms.b(), chamadaId, contas.bia(), sessaoBia, docBia, neg, AcaoDaChamada.ACEITAR);
    assertThat(aceitarTardio.get("erroCodigo").asString()).isEqualTo("CHAMADA_INEXISTENTE");
    assertThat(jvms.a().executar("expirar", Map.of("limite", 10)).get("expiradas").asInt())
        .isEqualTo(1);
    assertThat(jvms.jdbc().sql("select count(*) from ocupacao_voz").query(Long.class).single())
        .isZero();

    // Aceite em 44.999s funciona.
    jvms.limparVoz();
    jvms.definirRelogioPg(T0);
    JsonNode aberta2 =
        abrir(
            jvms.a(),
            "CONEXAO",
            UUID.randomUUID().toString(),
            contas.ana(),
            contas.bia(),
            contas.ana(),
            sessaoAna,
            docAna);
    jvms.avancarRelogioPg(Duration.ofSeconds(25));
    atualizar(
        jvms.a(),
        aberta2.get("id").asString(),
        contas.ana(),
        sessaoAna,
        docAna,
        aberta2.get("negociacao").asLong(),
        AcaoDaChamada.BATIMENTO);
    jvms.avancarRelogioPg(Duration.ofMillis(19_999));
    JsonNode aceitaNoLimite =
        atualizar(
            jvms.b(),
            aberta2.get("id").asString(),
            contas.bia(),
            sessaoBia,
            docBia,
            aberta2.get("negociacao").asLong(),
            AcaoDaChamada.ACEITAR);
    assertThat(aceitaNoLimite.get("estado").asString()).isEqualTo("ATIVA");
  }

  @Test
  void destinatarioSemDonoPermaneceReservadoAteToqueAte() throws Exception {
    UUID sessaoAna = UUID.randomUUID();
    UUID docAna = UUID.randomUUID();
    JsonNode aberta =
        abrir(
            jvms.a(),
            "CONEXAO",
            UUID.randomUUID().toString(),
            contas.ana(),
            contas.bia(),
            contas.ana(),
            sessaoAna,
            docAna);
    String chamadaId = aberta.get("id").asString();
    long neg = aberta.get("negociacao").asLong();

    // Iniciador renova o próprio lease aos 20s (lease vai até 50s).
    jvms.avancarRelogioPg(Duration.ofSeconds(20));
    atualizar(jvms.a(), chamadaId, contas.ana(), sessaoAna, docAna, neg, AcaoDaChamada.BATIMENTO);

    // Aos 30s e aos 44.999s, Bia continua sem dono mas reservada até toque_ate.
    jvms.avancarRelogioPg(Duration.ofSeconds(10));
    JsonNode disputa30s =
        abrir(
            jvms.b(),
            "CONEXAO",
            UUID.randomUUID().toString(),
            contas.carol(),
            contas.bia(),
            contas.carol(),
            UUID.randomUUID(),
            UUID.randomUUID());
    assertThat(disputa30s.get("erroCodigo").asString()).isEqualTo("VOZ_INDISPONIVEL");

    jvms.avancarRelogioPg(Duration.ofMillis(14_999));
    JsonNode disputa44999 =
        abrir(
            jvms.b(),
            "CONEXAO",
            UUID.randomUUID().toString(),
            contas.carol(),
            contas.bia(),
            contas.carol(),
            UUID.randomUUID(),
            UUID.randomUUID());
    assertThat(disputa44999.get("erroCodigo").asString()).isEqualTo("VOZ_INDISPONIVEL");
    assertThat(contarOcupacoesDaConta(contas.bia())).isEqualTo(1);

    // Aos 45.000s, toque vence e nova chamada para Bia passa a ser permitida.
    jvms.avancarRelogioPg(Duration.ofMillis(1));
    JsonNode disputa45s =
        abrir(
            jvms.b(),
            "CONEXAO",
            UUID.randomUUID().toString(),
            contas.carol(),
            contas.bia(),
            contas.carol(),
            UUID.randomUUID(),
            UUID.randomUUID());
    assertThat(disputa45s.get("estado").asString()).isEqualTo("TOCANDO");
    assertThat(
            jvms.jdbc()
                .sql("select estado from chamada_voz where id = :id")
                .param("id", UUID.fromString(chamadaId))
                .query(String.class)
                .single())
        .isEqualTo("EXPIRADA");
  }

  @Test
  void horaJvmDivergenteNaoMudaPrazo() throws Exception {
    try (JvmsDeVoz divergentes = JvmsDeVoz.iniciarComRelogiosJvmDivergentes(-3600, +3600)) {
      JvmsDeVoz.Contas contasDiv = divergentes.contas();
      Instant agoraA =
          Instant.parse(divergentes.a().executar("agora", Map.of()).get("agora").asString());
      Instant agoraB =
          Instant.parse(divergentes.b().executar("agora", Map.of()).get("agora").asString());
      Instant clockA =
          Instant.parse(divergentes.a().executar("agora", Map.of()).get("clockJvm").asString());
      Instant clockB =
          Instant.parse(divergentes.b().executar("agora", Map.of()).get("clockJvm").asString());

      assertThat(Duration.between(clockA, clockB).abs()).isGreaterThan(Duration.ofMinutes(100));
      assertThat(Duration.between(agoraA, agoraB).abs()).isLessThan(Duration.ofSeconds(5));

      UUID sessaoAna = UUID.randomUUID();
      UUID docAna = UUID.randomUUID();
      UUID sessaoBia = UUID.randomUUID();
      UUID docBia = UUID.randomUUID();
      // JVM A (-1h no Clock JVM) abre chamada; JVM B (+1h no Clock JVM) precisa enxergar viva.
      JsonNode aberta =
          abrir(
              divergentes.a(),
              "CONEXAO",
              UUID.randomUUID().toString(),
              contasDiv.ana(),
              contasDiv.bia(),
              contasDiv.ana(),
              sessaoAna,
              docAna);
      String chamadaId = aberta.get("id").asString();
      assertThat(
              divergentes
                  .b()
                  .executar("atualDe", Map.of("conta", contasDiv.bia().valor().toString()))
                  .get("presente")
                  .asBoolean())
          .isTrue();

      // Aceita pela JVM B (+1h): a chamada deve continuar viva no PG.
      JsonNode aceita =
          atualizar(
              divergentes.b(),
              chamadaId,
              contasDiv.bia(),
              sessaoBia,
              docBia,
              aberta.get("negociacao").asLong(),
              AcaoDaChamada.ACEITAR);
      assertThat(aceita.get("estado").asString()).isEqualTo("ATIVA");

      // Se o toque/lease vencer no PG (via SQL de teste), JVM A (-1h) também vê expirado!
      divergentes
          .jdbc()
          .sql("update ocupacao_voz set vence_em = clock_timestamp() - interval '1 second'")
          .update();
      assertThat(
              divergentes
                  .a()
                  .executar("atualDe", Map.of("conta", contasDiv.ana().valor().toString()))
                  .get("presente")
                  .asBoolean())
          .isFalse();
    }
  }

  @Test
  void leaseVencidoNuncaRessuscitaMesmoId() throws Exception {
    UUID sessaoAna = UUID.randomUUID();
    UUID docAna = UUID.randomUUID();
    UUID sessaoBia = UUID.randomUUID();
    UUID docBia = UUID.randomUUID();
    JsonNode aberta =
        abrir(
            jvms.a(),
            "CONEXAO",
            UUID.randomUUID().toString(),
            contas.ana(),
            contas.bia(),
            contas.ana(),
            sessaoAna,
            docAna);
    String chamadaId = aberta.get("id").asString();
    JsonNode aceita =
        atualizar(
            jvms.b(),
            chamadaId,
            contas.bia(),
            sessaoBia,
            docBia,
            aberta.get("negociacao").asLong(),
            AcaoDaChamada.ACEITAR);
    long neg = aceita.get("negociacao").asLong();
    long versaoAntes = aceita.get("versao").asLong();
    Instant venceAntes = Instant.parse(ocupacaoDe(aceita, contas.ana()).get("venceEm").asString());

    // Vence o lease aos 30s.
    jvms.avancarRelogioPg(Duration.ofSeconds(30));

    assertThat(
            atualizar(
                    jvms.a(),
                    chamadaId,
                    contas.ana(),
                    sessaoAna,
                    docAna,
                    neg,
                    AcaoDaChamada.BATIMENTO)
                .get("erroCodigo")
                .asString())
        .isEqualTo("CHAMADA_INEXISTENTE");
    assertThat(
            retomar(jvms.a(), chamadaId, contas.ana(), sessaoAna, docAna, false)
                .get("erroCodigo")
                .asString())
        .isEqualTo("CHAMADA_INEXISTENTE");
    assertThat(
            retomar(jvms.b(), chamadaId, contas.ana(), sessaoAna, UUID.randomUUID(), true)
                .get("erroCodigo")
                .asString())
        .isEqualTo("CHAMADA_INEXISTENTE");

    // Zero linhas afetadas pelo heartbeat/retomar vencidos.
    long versaoDepois =
        jvms.jdbc()
            .sql("select versao from chamada_voz where id = :id")
            .param("id", UUID.fromString(chamadaId))
            .query(Long.class)
            .single();
    Instant venceDepois =
        jvms.jdbc()
            .sql("select vence_em from ocupacao_voz where conta_id = :conta")
            .param("conta", contas.ana().valor())
            .query(Instant.class)
            .single();
    assertThat(versaoDepois).isEqualTo(versaoAntes);
    assertThat(venceDepois).isEqualTo(venceAntes);
  }

  @Test
  void sessaoEClienteFixamDono() throws Exception {
    UUID sessao1 = UUID.randomUUID();
    UUID doc1 = UUID.randomUUID();
    UUID doc2 = UUID.randomUUID();
    UUID sessaoBia = UUID.randomUUID();
    UUID docBia = UUID.randomUUID();

    JsonNode aberta =
        abrir(
            jvms.a(),
            "CONEXAO",
            UUID.randomUUID().toString(),
            contas.ana(),
            contas.bia(),
            contas.ana(),
            sessao1,
            doc1);
    String chamadaId = aberta.get("id").asString();
    JsonNode aceita =
        atualizar(
            jvms.b(),
            chamadaId,
            contas.bia(),
            sessaoBia,
            docBia,
            aberta.get("negociacao").asLong(),
            AcaoDaChamada.ACEITAR);
    long neg = aceita.get("negociacao").asLong();

    // Dono original liga o microfone.
    JsonNode micLigado =
        atualizar(
            jvms.a(), chamadaId, contas.ana(), sessao1, doc1, neg, AcaoDaChamada.MICROFONE_LIGADO);
    assertThat(ocupacaoDe(micLigado, contas.ana()).get("microfone").asBoolean()).isTrue();
    assertThat(micLigado.get("negociacao").asLong()).isEqualTo(neg);
    long versaoAntesTakeover = micLigado.get("versao").asLong();

    // Segundo documento sem takeover explícito é recusado e afeta zero linhas.
    assertThat(
            atualizar(
                    jvms.b(), chamadaId, contas.ana(), sessao1, doc2, neg, AcaoDaChamada.BATIMENTO)
                .get("erroCodigo")
                .asString())
        .isEqualTo("VOZ_INDISPONIVEL");
    assertThat(
            retomar(jvms.b(), chamadaId, contas.ana(), sessao1, doc2, false)
                .get("erroCodigo")
                .asString())
        .isEqualTo("VOZ_INDISPONIVEL");
    assertThat(
            jvms.jdbc()
                .sql("select versao from chamada_voz where id = :id")
                .param("id", UUID.fromString(chamadaId))
                .query(Long.class)
                .single())
        .isEqualTo(versaoAntesTakeover);

    // Takeover explícito (substituir=true) troca dono, incrementa negociação e desliga microfone.
    jvms.avancarRelogioPg(Duration.ofSeconds(4));
    JsonNode takeover = retomar(jvms.b(), chamadaId, contas.ana(), sessao1, doc2, true);
    assertThat(takeover.get("negociacao").asLong()).isGreaterThan(neg);
    assertThat(takeover.get("versao").asLong()).isGreaterThan(versaoAntesTakeover);
    JsonNode ocAna = ocupacaoDe(takeover, contas.ana());
    assertThat(ocAna.get("clienteId").asString()).isEqualTo(doc2.toString());
    assertThat(ocAna.get("microfone").asBoolean()).isFalse();
    assertThat(Instant.parse(ocAna.get("venceEm").asString())).isEqualTo(T0.plusSeconds(34));

    // Dono antigo não consegue mais operar (afeta zero linhas).
    long negNova = takeover.get("negociacao").asLong();
    long versaoPosTakeover = takeover.get("versao").asLong();
    assertThat(
            atualizar(
                    jvms.a(), chamadaId, contas.ana(), sessao1, doc1, neg, AcaoDaChamada.BATIMENTO)
                .get("erroCodigo")
                .asString())
        .isEqualTo("CHAMADA_INEXISTENTE");
    assertThat(
            atualizar(
                    jvms.a(),
                    chamadaId,
                    contas.ana(),
                    sessao1,
                    doc1,
                    negNova,
                    AcaoDaChamada.BATIMENTO)
                .get("erroCodigo")
                .asString())
        .isEqualTo("VOZ_INDISPONIVEL");
    assertThat(
            jvms.jdbc()
                .sql("select versao from chamada_voz where id = :id")
                .param("id", UUID.fromString(chamadaId))
                .query(Long.class)
                .single())
        .isEqualTo(versaoPosTakeover);
  }

  @Test
  void retomarMesmoDonoVivoRenovaLeaseProprioEDesligaMicrofone() throws Exception {
    UUID sessaoAna = UUID.randomUUID();
    UUID docAna = UUID.randomUUID();
    UUID sessaoBia = UUID.randomUUID();
    UUID docBia = UUID.randomUUID();

    JsonNode aberta =
        abrir(
            jvms.a(),
            "CONEXAO",
            UUID.randomUUID().toString(),
            contas.ana(),
            contas.bia(),
            contas.ana(),
            sessaoAna,
            docAna);
    String chamadaId = aberta.get("id").asString();
    JsonNode aceita =
        atualizar(
            jvms.b(),
            chamadaId,
            contas.bia(),
            sessaoBia,
            docBia,
            aberta.get("negociacao").asLong(),
            AcaoDaChamada.ACEITAR);
    long neg = aceita.get("negociacao").asLong();
    Instant venceBiaAntes =
        Instant.parse(ocupacaoDe(aceita, contas.bia()).get("venceEm").asString());

    JsonNode comMic =
        atualizar(
            jvms.a(),
            chamadaId,
            contas.ana(),
            sessaoAna,
            docAna,
            neg,
            AcaoDaChamada.MICROFONE_LIGADO);
    assertThat(ocupacaoDe(comMic, contas.ana()).get("microfone").asBoolean()).isTrue();
    long versaoAntes = comMic.get("versao").asLong();

    jvms.avancarRelogioPg(Duration.ofSeconds(7));
    JsonNode retomada = retomar(jvms.b(), chamadaId, contas.ana(), sessaoAna, docAna, false);
    assertThat(retomada.get("versao").asLong()).isGreaterThan(versaoAntes);
    assertThat(retomada.get("negociacao").asLong()).isGreaterThan(neg);
    JsonNode ocAna = ocupacaoDe(retomada, contas.ana());
    JsonNode ocBia = ocupacaoDe(retomada, contas.bia());
    assertThat(ocAna.get("microfone").asBoolean()).isFalse();
    assertThat(Instant.parse(ocAna.get("venceEm").asString())).isEqualTo(T0.plusSeconds(37));
    assertThat(Instant.parse(ocBia.get("venceEm").asString())).isEqualTo(venceBiaAntes);

    // Encerrar remove ambas as ocupações e muda estado para ENCERRADA, mesmo com a negociação de
    // antes da retomada: quem desliga pode ainda não ter visto a nova.
    JsonNode encerrada =
        atualizar(
            jvms.a(),
            chamadaId,
            contas.ana(),
            sessaoAna,
            docAna,
            neg,
            AcaoDaChamada.ENCERRAR);
    assertThat(encerrada.get("estado").asString()).isEqualTo("ENCERRADA");
    assertThat(jvms.jdbc().sql("select count(*) from ocupacao_voz").query(Long.class).single())
        .isZero();
  }

  @Test
  void explainPlanDasConsultasDeChamadaEOcupacao() throws Exception {
    UUID sessaoAna = UUID.randomUUID();
    UUID docAna = UUID.randomUUID();
    abrir(
        jvms.a(),
        "CONEXAO",
        UUID.randomUUID().toString(),
        contas.ana(),
        contas.bia(),
        contas.ana(),
        sessaoAna,
        docAna);

    List<String> planoOcupacoes =
        jvms.jdbc()
            .sql(
                "explain (analyze, buffers) select * from ocupacao_voz where conta_id in (:a, :b) order by conta_id")
            .param("a", contas.ana().valor())
            .param("b", contas.bia().valor())
            .query(String.class)
            .list();
    List<String> planoContextoVivo =
        jvms.jdbc()
            .sql(
                "explain (analyze, buffers) select * from chamada_voz where contexto_tipo = 'CONEXAO' and contexto_id = :id and encerrada_em is null")
            .param("id", UUID.randomUUID().toString())
            .query(String.class)
            .list();
    List<String> planoExpiracao =
        jvms.jdbc()
            .sql(
                """
                explain (analyze, buffers)
                select c.id from chamada_voz c
                where c.encerrada_em is null
                  and ((c.estado = 'TOCANDO' and c.toque_ate <= clock_timestamp())
                    or exists (select 1 from ocupacao_voz o where o.chamada_id = c.id and o.vence_em <= clock_timestamp()))
                order by c.id limit 100
                """)
            .query(String.class)
            .list();
    List<String> planoColetaTerminal =
        jvms.jdbc()
            .sql(
                "explain (analyze, buffers) select id from chamada_voz where encerrada_em < clock_timestamp() - interval '10 minutes' order by encerrada_em, id limit 1000")
            .query(String.class)
            .list();

    assertThat(String.join("\n", planoOcupacoes)).contains("Execution Time");
    assertThat(String.join("\n", planoContextoVivo)).contains("Execution Time");
    assertThat(String.join("\n", planoExpiracao)).contains("Execution Time");
    assertThat(String.join("\n", planoColetaTerminal)).contains("Execution Time");
    System.out.println("EXPLAIN ocupacoes:\n" + String.join("\n", planoOcupacoes));
    System.out.println("EXPLAIN contexto_vivo:\n" + String.join("\n", planoContextoVivo));
    System.out.println("EXPLAIN expiracao:\n" + String.join("\n", planoExpiracao));
    System.out.println("EXPLAIN coleta_terminal:\n" + String.join("\n", planoColetaTerminal));
  }

  private static JsonNode abrir(
      JvmsDeVoz.No no,
      String contextoTipo,
      String contextoId,
      ContaId a,
      ContaId b,
      ContaId iniciador,
      UUID sessaoId,
      UUID clienteId)
      throws Exception {
    return no.executar(
        "abrir",
        Map.of(
            "contextoTipo",
            contextoTipo,
            "contextoId",
            contextoId,
            "contaA",
            a.valor().toString(),
            "contaB",
            b.valor().toString(),
            "iniciador",
            iniciador.valor().toString(),
            "sessaoId",
            sessaoId.toString(),
            "clienteId",
            clienteId.toString()));
  }

  private static JsonNode atualizar(
      JvmsDeVoz.No no,
      String chamadaId,
      ContaId conta,
      UUID sessaoId,
      UUID clienteId,
      long negociacao,
      AcaoDaChamada acao)
      throws Exception {
    return no.executar(
        "atualizar",
        Map.of(
            "chamadaId",
            chamadaId,
            "conta",
            conta.valor().toString(),
            "sessaoId",
            sessaoId.toString(),
            "clienteId",
            clienteId.toString(),
            "negociacao",
            negociacao,
            "acao",
            acao.name()));
  }

  private static JsonNode retomar(
      JvmsDeVoz.No no,
      String chamadaId,
      ContaId conta,
      UUID sessaoId,
      UUID clienteId,
      boolean substituir)
      throws Exception {
    return no.executar(
        "retomar",
        Map.of(
            "chamadaId",
            chamadaId,
            "conta",
            conta.valor().toString(),
            "sessaoId",
            sessaoId.toString(),
            "clienteId",
            clienteId.toString(),
            "substituir",
            substituir));
  }

  private static JsonNode ocupacaoDe(JsonNode chamada, ContaId conta) {
    String esperado = conta.valor().toString();
    JsonNode a = chamada.get("ocupacaoA");
    if (a != null && esperado.equals(a.get("conta").asString())) {
      return a;
    }
    JsonNode b = chamada.get("ocupacaoB");
    if (b != null && esperado.equals(b.get("conta").asString())) {
      return b;
    }
    throw new AssertionError("Ocupação ausente para a conta esperada");
  }

  private static int contarOcupacoesDaConta(ContaId conta) {
    return jvms.jdbc()
        .sql("select count(*) from ocupacao_voz where conta_id = :conta")
        .param("conta", conta.valor())
        .query(Integer.class)
        .single();
  }
}
