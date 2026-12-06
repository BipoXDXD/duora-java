package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.web.BancoDeTeste;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ResumoDaFilaTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1994, 4, 10);

  @Autowired private ContasDeTeste contas;
  @Autowired private ResumoDaFila resumo;

  @Test
  void filaVaziaRetornaZerosEOpcionaisVazios() {
    EstadoDaFila estado = resumo.agora();

    assertThat(estado)
        .isEqualTo(
            new EstadoDaFila(
                0, 0, 0, 0, 0, 0, 0, 0, java.util.Optional.empty(), java.util.Optional.empty()));
  }

  @Test
  void consolidaTodasAsFilasCalculandoVencidasMaisAntigaEProximoPrazo() {
    ContaDeTeste admin = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    ContaDeTeste ana = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    ContaDeTeste bia = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    ContaDeTeste carol = contas.criar(EstadoConta.ATIVA, NASCIMENTO);
    ContaDeTeste banida1 = contas.criar(EstadoConta.BANIDA, NASCIMENTO);
    ContaDeTeste banida2 = contas.criar(EstadoConta.BANIDA, NASCIMENTO);

    Instant agora = INICIO;
    // Denúncia P0 vencida (12h + 1s atrás) e P0 no limite exato (12h atrás -> NÃO vencida).
    inserirDenuncia(
        UUID.randomUUID(),
        "PESSOA",
        ana,
        bia,
        "PARECE_MENOR",
        "PENDENTE",
        agora.minusSeconds(43201));
    inserirDenuncia(
        UUID.randomUUID(),
        "PESSOA",
        carol,
        bia,
        "PARECE_MENOR",
        "PENDENTE",
        agora.minus(Duration.ofHours(12)));
    // Denúncia P1 de triagem no prazo (criada há 1h -> prazo +23h) e P2 vencida (49h atrás).
    inserirDenuncia(
        UUID.randomUUID(),
        "TRIAGEM",
        null,
        ana,
        "OUTRO",
        "PENDENTE",
        agora.minus(Duration.ofHours(1)));
    inserirDenuncia(
        UUID.randomUUID(),
        "PESSOA",
        ana,
        carol,
        "OUTRO",
        "PENDENTE",
        agora.minus(Duration.ofHours(49)));
    // Denúncia já confirmada não deve entrar.
    inserirDenuncia(
        UUID.randomUUID(),
        "PESSOA",
        carol,
        ana,
        "PARECE_MENOR",
        "CONFIRMADA",
        agora.minus(Duration.ofHours(30)));

    // Duas fotos pendentes: uma vencida (25h atrás -> prazo -1h), uma em dia (2h atrás).
    inserirFoto(ana, "PENDENTE", agora.minus(Duration.ofHours(25)));
    inserirFoto(bia, "PENDENTE", agora.minus(Duration.ofHours(2)));
    inserirFoto(carol, "APROVADA", agora.minus(Duration.ofHours(40)));

    // Recursos: um pendente em dia (10h atrás -> prazo +38h) e um só com token (não enviado).
    inserirBanimento(banida1, admin, agora.minus(Duration.ofHours(12)));
    inserirRecurso(
        banida1, "token-1", "Por favor reavaliem.", agora.minus(Duration.ofHours(10)), null, null);
    inserirBanimento(banida2, admin, agora.minus(Duration.ofHours(50)));
    inserirRecurso(banida2, "token-2", null, null, null, null);

    // Denúncias públicas: uma PARECE_MENOR (P0 -> 12h) criada há 11h (vence em +1h -> próximo
    // prazo!),
    // e uma OUTRO (P2 -> 48h) criada há 60h (mais antiga geral, vencida!).
    Instant maisAntigaPublica = agora.minus(Duration.ofHours(60));
    Instant proximoPrazoEsperado = agora.minus(Duration.ofHours(11)).plus(Duration.ofHours(12));
    inserirDenunciaPublica("OUTRO", maisAntigaPublica, "PENDENTE");
    inserirDenunciaPublica("PARECE_MENOR", agora.minus(Duration.ofHours(11)), "PENDENTE");
    inserirDenunciaPublica("ABUSO_INFANTIL", agora.minus(Duration.ofHours(80)), "RESOLVIDA");

    // Caso de abuso infantil: um aberto sem material apagado (P0 -> vencido se criado há 13h),
    // e um totalmente encerrado.
    inserirCasoAbuso(
        admin, agora.minus(Duration.ofHours(13)), agora.minus(Duration.ofHours(12)), null);
    inserirCasoAbuso(
        admin,
        agora.minus(Duration.ofHours(20)),
        agora.minus(Duration.ofHours(19)),
        agora.minus(Duration.ofHours(18)));

    EstadoDaFila estado = resumo.agora();

    assertThat(estado.p0Pendentes()).isEqualTo(2);
    assertThat(estado.p1Pendentes()).isEqualTo(1);
    assertThat(estado.p2Pendentes()).isEqualTo(1);
    assertThat(estado.fotosPendentes()).isEqualTo(2);
    assertThat(estado.recursosPendentes()).isEqualTo(1);
    assertThat(estado.denunciasPublicasPendentes()).isEqualTo(2);
    assertThat(estado.casosAbertos()).isEqualTo(1);
    // Vencidas: 1 denúncia P0 + 1 denúncia P2 + 1 foto P1 + 1 denúncia pública P2 + 1 caso P0 = 5.
    assertThat(estado.vencidas()).isEqualTo(5);
    assertThat(estado.maisAntigaPendente()).contains(maisAntigaPublica);
    // Menor prazo entre todas as filas: denúncia pública P2 (-12h), caso P0 (-1h), denúncia P2
    // (-1h),
    // foto (-1h), denúncia P0 (-1s), etc. -> o menor prazo é maisAntigaPublica + 48h = agora - 12h!
    assertThat(estado.proximoPrazo()).contains(maisAntigaPublica.plus(Duration.ofHours(48)));

    // Quando não há itens vencidos, proximoPrazo aponta para o próximo SLA futuro.
    jdbc.sql("delete from denuncia").update();
    jdbc.sql("delete from foto").update();
    jdbc.sql("delete from caso_abuso_infantil").update();
    jdbc.sql("delete from denuncia_publica where motivo = 'OUTRO'").update();
    EstadoDaFila semVencidas = resumo.agora();
    assertThat(semVencidas.vencidas()).isZero();
    assertThat(semVencidas.proximoPrazo()).contains(proximoPrazoEsperado);
  }

  private void inserirDenuncia(
      UUID id,
      String origem,
      ContaDeTeste denunciante,
      ContaDeTeste denunciado,
      String motivo,
      String situacao,
      Instant criadaEm) {
    jdbc.sql(
            """
            insert into denuncia
              (id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
               situacao, criada_em, resolvida_em)
            values
              (:id, :origem, :denunciante, :denunciado, :motivo, 'ENCONTRO', :ref,
               :situacao, :em, :resolvidaEm)
            """)
        .param("id", id)
        .param("origem", origem)
        .param("denunciante", denunciante == null ? null : denunciante.id().valor())
        .param("denunciado", denunciado.id().valor())
        .param("motivo", motivo)
        .param("ref", UUID.randomUUID().toString())
        .param("situacao", situacao)
        .param("em", utc(criadaEm))
        .param("resolvidaEm", "PENDENTE".equals(situacao) ? null : utc(criadaEm.plusSeconds(60)))
        .update();
  }

  private void inserirFoto(ContaDeTeste conta, String estado, Instant enviadaEm) {
    jdbc.sql(
            """
            insert into foto (id, conta_id, estado, largura, altura, enviada_em, decidida_em)
            values (:id, :conta, :estado, 400, 400, :em, :decididaEm)
            """)
        .param("id", UUID.randomUUID())
        .param("conta", conta.id().valor())
        .param("estado", estado)
        .param("em", utc(enviadaEm))
        .param("decididaEm", "PENDENTE".equals(estado) ? null : utc(enviadaEm.plusSeconds(30)))
        .update();
  }

  private void inserirBanimento(ContaDeTeste alvo, ContaDeTeste admin, Instant banidaEm) {
    jdbc.sql(
            """
            insert into banimento (conta_id, motivo, admin, banida_em)
            values (:conta, 'DENUNCIA_CONFIRMADA', :admin, :em)
            """)
        .param("conta", alvo.id().valor())
        .param("admin", admin.id().valor())
        .param("em", utc(banidaEm))
        .update();
  }

  private void inserirRecurso(
      ContaDeTeste conta,
      String token,
      String texto,
      Instant enviadoEm,
      String decisao,
      Instant decididoEm) {
    jdbc.sql(
            """
            insert into recurso
              (id, conta_id, token_hash, token_expira_em, texto, enviado_em, decisao, decidido_em)
            values
              (:id, :conta, :hash, :expira, :texto, :enviadoEm, :decisao, :decididoEm)
            """)
        .param("id", UUID.randomUUID())
        .param("conta", conta.id().valor())
        .param("hash", token.getBytes(StandardCharsets.UTF_8))
        .param("expira", utc(INICIO.plus(Duration.ofDays(7))))
        .param("texto", texto)
        .param("enviadoEm", enviadoEm == null ? null : utc(enviadoEm))
        .param("decisao", decisao)
        .param("decididoEm", decididoEm == null ? null : utc(decididoEm))
        .update();
  }

  private void inserirDenunciaPublica(String motivo, Instant criadaEm, String situacao) {
    jdbc.sql(
            """
            insert into denuncia_publica (id, motivo, descricao, criada_em, situacao, resolvida_em)
            values (:id, :motivo, 'Descricao valida de teste publico.', :em, :situacao, :resolvidaEm)
            """)
        .param("id", UUID.randomUUID())
        .param("motivo", motivo)
        .param("em", utc(criadaEm))
        .param("situacao", situacao)
        .param("resolvidaEm", "PENDENTE".equals(situacao) ? null : utc(criadaEm.plusSeconds(60)))
        .update();
  }

  private void inserirCasoAbuso(
      ContaDeTeste admin, Instant criadoEm, Instant reportadoEm, Instant materialApagadoEm) {
    jdbc.sql(
            """
            insert into caso_abuso_infantil
              (id, imagem_id, origem, protocolo, reportado_em, reportado_por,
               material_apagado_em, material_apagado_por, criado_em, criado_por)
            values
              (:id, :img, 'ADMIN', :protocolo, :reportadoEm, :reportadoPor,
               :apagadoEm, :apagadoPor, :criadoEm, :criadoPor)
            """)
        .param("id", UUID.randomUUID())
        .param("img", UUID.randomUUID())
        .param("protocolo", reportadoEm == null ? null : "NCMEC-123")
        .param("reportadoEm", reportadoEm == null ? null : utc(reportadoEm))
        .param("reportadoPor", reportadoEm == null ? null : admin.id().valor())
        .param("apagadoEm", materialApagadoEm == null ? null : utc(materialApagadoEm))
        .param("apagadoPor", materialApagadoEm == null ? null : admin.id().valor())
        .param("criadoEm", utc(criadoEm))
        .param("criadoPor", admin.id().valor())
        .update();
  }

  private static OffsetDateTime utc(Instant instante) {
    return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
  }
}
