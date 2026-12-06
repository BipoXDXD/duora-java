package bipotheking.net.duora.moderacao;

import static org.assertj.core.api.Assertions.assertThat;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.conta.EstadoConta;
import bipotheking.net.duora.moderacao.dominio.Severidade;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.web.BancoDeTeste;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class FilaDeDenunciasTest extends BancoDeTeste {

  private static final LocalDate NASCIMENTO = LocalDate.of(1995, 3, 1);

  @Autowired private ContasDeTeste contas;
  @Autowired private FilaDeDenuncias fila;
  @Autowired private PlatformTransactionManager gerenciador;

  @Test
  void filaPaginaDe50EmOrdemDePrioridadeEPrazo() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    Instant base = relogio.instant();

    // 60 P2 antigas (criadas em base -> prazo base + 48h).
    for (int i = 0; i < 60; i++) {
      inserirDenunciaPessoa(
          UUID.randomUUID(), ana, bia, "OUTRO", "PENDENTE", base.plusSeconds(i), null);
    }
    // 3 P0 mais novas (criadas em base + 2h -> prazo base + 14h < base + 48h).
    List<UUID> p0Ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    for (int i = 0; i < p0Ids.size(); i++) {
      inserirDenunciaPessoa(
          p0Ids.get(i),
          ana,
          bia,
          "PARECE_MENOR",
          "PENDENTE",
          base.plus(Duration.ofHours(2)).plusSeconds(i),
          null);
    }

    List<DenunciaNaFila> pagina0 = fila.pendentes(0);
    List<DenunciaNaFila> pagina1 = fila.pendentes(1);

    assertThat(pagina0).hasSize(50);
    assertThat(pagina1).hasSize(13);
    assertThat(pagina0.subList(0, 3))
        .extracting(DenunciaNaFila::severidade)
        .containsOnly(Severidade.P0);
    assertThat(pagina0.subList(0, 3))
        .extracting(DenunciaNaFila::id)
        .containsExactlyElementsOf(p0Ids);
  }

  @Test
  void triagemEntraComoP1SemDenuncianteEResolvidasNaoAparecem() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID triagemId = UUID.randomUUID();
    UUID confirmadaId = UUID.randomUUID();
    UUID encerradaId = UUID.randomUUID();

    jdbc.sql(
            """
            insert into denuncia
              (id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref, situacao, criada_em)
            values
              (:id, 'TRIAGEM', null, :denunciado, 'IMAGEM_SENSIVEL', 'IMAGEM_ENCONTRO', :ref, 'PENDENTE', :em)
            """)
        .param("id", triagemId)
        .param("denunciado", bia.id().valor())
        .param("ref", UUID.randomUUID().toString())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();

    inserirDenunciaPessoa(
        confirmadaId, ana, bia, "ASSEDIO", "CONFIRMADA", relogio.instant(), relogio.instant());
    inserirDenunciaPessoa(
        encerradaId, ana, bia, "OUTRO", "ENCERRADA", relogio.instant(), relogio.instant());

    List<DenunciaNaFila> pendentes = fila.pendentes(0);
    assertThat(pendentes).hasSize(1);
    assertThat(pendentes.getFirst().id()).isEqualTo(triagemId);
    assertThat(pendentes.getFirst().severidade()).isEqualTo(Severidade.P1);
    assertThat(pendentes.getFirst().origem()).isEqualTo("TRIAGEM");

    DetalheDaDenuncia detalhe = fila.detalhe(triagemId).orElseThrow();
    assertThat(detalhe.denuncianteApelido()).isEqualTo("Triagem automática");
    assertThat(detalhe.severidade()).isEqualTo(Severidade.P1);
    assertThat(detalhe.situacaoDoDenunciado()).isEqualTo(EstadoConta.ATIVA);
  }

  @Test
  void detalheUnificaEvidenciaV102EClipeV107() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    UUID conexaoId = UUID.randomUUID();
    ParDeContas par = ParDeContas.de(ana.id(), bia.id());
    jdbc.sql("insert into conexao (id, conta_menor, conta_maior, criada_em) values (:id,:a,:b,:em)")
        .param("id", conexaoId)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();

    UUID denunciaId = UUID.randomUUID();
    UUID msgId = UUID.randomUUID();
    jdbc.sql(
            """
            insert into denuncia
              (id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
               situacao, criada_em, resolvida_em)
            values
              (:id, 'PESSOA', :denunciante, :denunciado, 'SPAM_OU_GOLPE', 'MENSAGEM_CONEXAO',
               :ref, 'PENDENTE', :em, null)
            """)
        .param("id", denunciaId)
        .param("denunciante", ana.id().valor())
        .param("denunciado", bia.id().valor())
        .param("ref", msgId.toString())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into evidencia_mensagem_conexao
              (denuncia_id, conexao_id, mensagem_id, seq, tipo, texto, criada_em)
            values (:denuncia, :conexao, :msg, 1, 'TEXTO', 'olhe https://exemplo.invalid/golpe', :em)
            """)
        .param("denuncia", denunciaId)
        .param("conexao", conexaoId)
        .param("msg", msgId)
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into clipe_de_voz
              (denuncia_id, conteudo, duracao_ms, bytes, recebido_em, consentimento_em)
            values (:denuncia, :conteudo, 1500, 4, :em, :em)
            """)
        .param("denuncia", denunciaId)
        .param("conteudo", new byte[] {1, 2, 3, 4})
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();

    DetalheDaDenuncia detalhe = fila.detalhe(denunciaId).orElseThrow();
    assertThat(detalhe.clipeDuracaoMs()).contains(1500);
    assertThat(detalhe.conteudo().disponivel()).isTrue();
    assertThat(detalhe.conteudo().contexto()).isEqualTo("Mensagem na conversa");
    assertThat(detalhe.conteudo().itens()).hasSize(1);
    assertThat(detalhe.conteudo().itens().getFirst().segmentos())
        .filteredOn(s -> "LINK".equals(s.tipo()))
        .extracting(s -> s.dominio())
        .containsExactly("exemplo.invalid");
  }

  @Test
  void consultaUsaOIndiceParcial() {
    ContaDeTeste ana = contas.criar("Ana", NASCIMENTO);
    ContaDeTeste bia = contas.criar("Bia", NASCIMENTO);
    // 5000 linhas (4900 resolvidas e 100 pendentes) + ANALYZE para refletir distribuição real.
    jdbc.sql(
            """
            insert into denuncia
              (id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
               situacao, criada_em, resolvida_em)
            select
              gen_random_uuid(),
              'PESSOA',
              :ana,
              :bia,
              'OUTRO',
              'ENCONTRO',
              gen_random_uuid()::text,
              case when g <= 100 then 'PENDENTE' else 'DESCARTADA' end,
              :em + (g * interval '1 second'),
              case when g <= 100 then null else :em end
            from generate_series(1, 5000) as g
            """)
        .param("ana", ana.id().valor())
        .param("bia", bia.id().valor())
        .param("em", relogio.instant().atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql("vacuum analyze denuncia").update();

    List<String> plano =
        new TransactionTemplate(gerenciador)
            .execute(_ ->
                jdbc.sql(
                        """
                        explain (format text)
                        select d.id, d.motivo, d.origem, d.denunciado, d.contexto_tipo, d.criada_em
                        from denuncia d
                        where d.situacao = 'PENDENTE'
                        order by (d.criada_em + case
                          when d.motivo = 'PARECE_MENOR' then (:p0Ms * interval '1 millisecond')
                          when d.origem = 'TRIAGEM' or d.motivo in ('IMAGEM_SENSIVEL', 'ASSEDIO')
                            then (:p1Ms * interval '1 millisecond')
                          else (:p2Ms * interval '1 millisecond')
                        end) asc, d.id asc
                        limit 50 offset 0
                        """)
                    .param("p0Ms", Duration.ofHours(12).toMillis())
                    .param("p1Ms", Duration.ofHours(24).toMillis())
                    .param("p2Ms", Duration.ofHours(48).toMillis())
                    .query(String.class)
                    .list());

    assertThat(String.join("\n", plano)).contains("denuncia_pendente_idx");
  }

  private void inserirDenunciaPessoa(
      UUID id,
      ContaDeTeste denunciante,
      ContaDeTeste denunciado,
      String motivo,
      String situacao,
      Instant criadaEm,
      Instant resolvidaEm) {
    jdbc.sql(
            """
            insert into denuncia
              (id, origem, denunciante, denunciado, motivo, contexto_tipo, contexto_ref,
               situacao, criada_em, resolvida_em)
            values
              (:id, 'PESSOA', :denunciante, :denunciado, :motivo, 'ENCONTRO', :ref,
               :situacao, :criadaEm, :resolvidaEm)
            """)
        .param("id", id)
        .param("denunciante", denunciante.id().valor())
        .param("denunciado", denunciado.id().valor())
        .param("motivo", motivo)
        .param("ref", UUID.randomUUID().toString())
        .param("situacao", situacao)
        .param("criadaEm", criadaEm.atOffset(ZoneOffset.UTC))
        .param("resolvidaEm", resolvidaEm == null ? null : resolvidaEm.atOffset(ZoneOffset.UTC))
        .update();
  }
}
