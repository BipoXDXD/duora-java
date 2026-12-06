package bipotheking.net.duora.eventos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bipotheking.net.duora.conta.ContasDeTeste;
import bipotheking.net.duora.conta.ContasDeTeste.ContaDeTeste;
import bipotheking.net.duora.pareamento.ParDeContas;
import bipotheking.net.duora.sala.EncontrosPrivados;
import bipotheking.net.duora.web.BancoDeTeste;
import bipotheking.net.duora.web.MesmaOrigem;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** A união de V é adquirida somente depois de todos os efeitos, inclusive a varredura global. */
@Import(EntregaEspia.class)
class ColetaDePublicacoesTest extends BancoDeTeste {

  @Autowired private ContasDeTeste contas;
  @Autowired private EncontrosPrivados privados;
  @Autowired private EntregaEspia espia;
  @Autowired private CanalDeEventos canal;
  @Autowired private TransactionTemplate transacao;

  @Test
  void reuniaoExigeTransacao() {
    assertThatThrownBy(canal::reunirNaTransacao)
        .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
  }

  @Test
  void requiresNewPublicaIndependenteEColetaRetomaSemVazarNoRollback() {
    var a = contas.criarAtiva().id();
    var b = contas.criarAtiva().id();
    espia.esquecer();
    TransactionTemplate nova = new TransactionTemplate(transacao.getTransactionManager());
    nova.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    transacao.executeWithoutResult(outer -> {
      canal.reunirNaTransacao();
      canal.publicar(a, new Evento("conexao.coleta.outer", Map.of()));
      assertThat(jdbc.sql("select count(*) from evento_conta").query(Long.class).single()).isZero();
      nova.executeWithoutResult(
          _ -> canal.publicar(b, new Evento("conexao.coleta.independente", Map.of())));
      assertThat(jdbc.sql("select nome from evento_conta").query(String.class).list())
          .containsExactly("conexao.coleta.independente");
      canal.publicar(a, new Evento("conexao.coleta.outerRetomou", Map.of()));
      outer.setRollbackOnly();
    });
    assertThat(jdbc.sql("select nome from evento_conta").query(String.class).list())
        .containsExactly("conexao.coleta.independente");
    assertThat(espia.acordadas()).containsExactly(b);
    transacao.executeWithoutResult(_ -> {
      canal.reunirNaTransacao();
      canal.publicar(a, new Evento("conexao.coleta.depoisRollback", Map.of()));
      relogio.avancar(Duration.ofSeconds(2));
      canal.publicar(a, new Evento("conexao.coleta.segunda", Map.of()));
    });
    assertThat(jdbc.sql("select nome from evento_conta order by seq").query(String.class).list())
        .containsExactly(
            "conexao.coleta.independente",
            "conexao.coleta.depoisRollback",
            "conexao.coleta.segunda");
    assertThat(
            jdbc.sql("select criado_em from evento_conta where conta_id=:conta order by seq")
                .param("conta", a.valor())
                .query((rs, linha) -> rs.getObject(1, OffsetDateTime.class).toInstant())
                .list())
        .containsExactly(INICIO, INICIO.plusSeconds(2));
    assertThat(espia.acordadas()).containsExactly(b, a);
  }

  @Test
  void varreduraDeCDEFReuneUniaoAntesDoPrimeiroAvisoDoConviteAB() throws Exception {
    List<ContaDeTeste> pessoas = prepararVarredura();
    UUID conexao = conectar(pessoas.get(0), pessoas.get(1));
    String ids =
        pessoas.stream()
            .map(p -> "'" + p.id().valor() + "'::uuid")
            .collect(Collectors.joining(","));
    jdbc.sql(
            """
            create function e2_sem_v_antes_da_mensagem() returns trigger language plpgsql as $$
            begin
              if exists(select 1 from evento_conta) then
                raise exception 'e2 V adquirido antes dos efeitos D/C';
              end if;
              return new;
            end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger e2_sem_v_antes_da_mensagem before insert on mensagem_conexao
            for each row execute function e2_sem_v_antes_da_mensagem()
            """)
        .update();
    jdbc.sql(
            """
            create function e2_uniao_v_antes_do_insert() returns trigger language plpgsql as $$
            declare destino uuid; chave bigint;
            begin
            """
                + " foreach destino in array array["
                + ids
                + "] loop\n"
                + """
                  chave := hashtextextended(destino::text,0);
                  if not exists(select 1 from pg_locks where pid=pg_backend_pid()
                      and locktype='advisory' and granted and objsubid=1
                      and classid::bigint=((chave >> 32) & 4294967295)
                      and objid::bigint=(chave & 4294967295)) then
                    raise exception 'e2 primeiro aviso sem uniao dos destinatarios';
                  end if;
                end loop;
                return new;
                end $$
                """)
        .update();
    jdbc.sql(
            """
            create trigger e2_uniao_v_antes_do_insert before insert on evento_conta
            for each row execute function e2_uniao_v_antes_do_insert()
            """)
        .update();
    try {
      criar(conexao, pessoas.get(0)).andExpect(status().isCreated());
      assertThat(
              jdbc.sql("select count(*) from evento_conta where nome='encontro.encerrado'")
                  .query(Long.class)
                  .single())
          .isEqualTo(4);
      assertThat(
              jdbc.sql("select count(*) from evento_conta where nome='chat.conexao.mensagem'")
                  .query(Long.class)
                  .single())
          .isEqualTo(2);
      assertThat(espia.acordadas())
          .containsExactlyInAnyOrderElementsOf(pessoas.stream().map(ContaDeTeste::id).toList());
    } finally {
      removerGatilhos();
    }
  }

  @Test
  void falhaNaPublicacaoFinalReverteVarreduraMensagemEncontroECota() throws Exception {
    List<ContaDeTeste> pessoas = prepararVarredura();
    UUID conexao = conectar(pessoas.get(0), pessoas.get(1));
    long cotasAntes =
        jdbc.sql("select coalesce(sum(usados),0) from uso_conta_nova").query(Long.class).single();
    jdbc.sql(
            """
            create function e2_falha_publicacao_final() returns trigger language plpgsql as $$
            begin raise exception 'e2 falha ao gravar a uniao final'; end $$
            """)
        .update();
    jdbc.sql(
            """
            create trigger e2_falha_publicacao_final before insert on evento_conta
            for each row execute function e2_falha_publicacao_final()
            """)
        .update();
    try {
      criar(conexao, pessoas.get(0)).andExpect(status().isInternalServerError());
      assertThat(jdbc.sql("select count(*) from encontro").query(Long.class).single()).isEqualTo(2);
      assertThat(
              jdbc.sql("select count(*) from encontro where encerrado_em is not null")
                  .query(Long.class)
                  .single())
          .isZero();
      assertThat(jdbc.sql("select count(*) from mensagem_conexao").query(Long.class).single())
          .isZero();
      assertThat(jdbc.sql("select count(*) from evento_conta").query(Long.class).single()).isZero();
      assertThat(
              jdbc.sql("select coalesce(sum(usados),0) from uso_conta_nova")
                  .query(Long.class)
                  .single())
          .isEqualTo(cotasAntes);
      assertThat(espia.acordadas()).isEmpty();
    } finally {
      removerGatilhos();
    }
  }

  private List<ContaDeTeste> prepararVarredura() {
    List<ContaDeTeste> pessoas =
        List.of(
            conta("Ana"),
            conta("Bia"),
            conta("Carol"),
            conta("Davi"),
            conta("Eva"),
            conta("Fabio"));
    for (int i : List.of(2, 4)) {
      var convite = privados.criar(pessoas.get(i).id(), Optional.of("terraco"), null);
      privados.entrar(pessoas.get(i + 1).id(), convite.convite(), null);
    }
    jdbc.sql("delete from evento_conta").update();
    espia.esquecer();
    relogio.avancar(Duration.ofMinutes(31));
    return pessoas;
  }

  private ContaDeTeste conta(String nome) {
    return contas.criar(nome, LocalDate.of(1990, 5, 10));
  }

  private UUID conectar(ContaDeTeste a, ContaDeTeste b) {
    UUID id = UUID.randomUUID();
    var par = ParDeContas.de(a.id(), b.id());
    jdbc.sql("insert into conexao(id,conta_menor,conta_maior,criada_em) values(:id,:a,:b,:em)")
        .param("id", id)
        .param("a", par.menor().valor())
        .param("b", par.maior().valor())
        .param("em", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
        .update();
    return id;
  }

  private org.springframework.test.web.servlet.ResultActions criar(UUID conexao, ContaDeTeste conta)
      throws Exception {
    return mvc.perform(
        post("/api/conexoes/{id}/convites", conexao)
            .cookie(new Cookie("duora_sessao", conta.cookie().substring("duora_sessao=".length())))
            .header(MesmaOrigem.CABECALHO, "1")
            .header("Idempotency-Key", "e2-coleta-0001")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"cenario\":\"terraco\"}"));
  }

  private void removerGatilhos() {
    jdbc.sql("drop trigger if exists e2_sem_v_antes_da_mensagem on mensagem_conexao").update();
    jdbc.sql("drop trigger if exists e2_uniao_v_antes_do_insert on evento_conta").update();
    jdbc.sql("drop trigger if exists e2_falha_publicacao_final on evento_conta").update();
    jdbc.sql("drop function if exists e2_sem_v_antes_da_mensagem()").update();
    jdbc.sql("drop function if exists e2_uniao_v_antes_do_insert()").update();
    jdbc.sql("drop function if exists e2_falha_publicacao_final()").update();
  }
}
